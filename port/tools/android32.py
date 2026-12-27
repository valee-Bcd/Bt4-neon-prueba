#!/usr/bin/env python3
"""Builds the Budokai Tenkaichi 3 engine for Android armeabi-v7a (32-bit ARM): the 32-bit fork of port/tools/android.py.

    port/tools/android32.py [compile] [link] [loader] [install]       (all four when none is named)
        -> port/build/android32/libbt3.so  (+ .dat .rel .mem), installed for the app

What is different from the arm64 build (android.py):
  - NO pointer lowering: on a 32-bit target the game's pointers are 4 bytes natively. ptr32.py, irfix.py, llc and the
    LLVM 21 / libclang toolchain are gone: the NDK's own clang does everything.
  - the PS2's float arithmetic: software float (-mfloat-abi=soft), so every float operation is a library call. On ARM EABI
    the calls are __aeabi_fadd, __aeabi_fmul, ... (on arm64 and x86 they are __addsf3, ...): port/android/plat_aeabi_shim.c
    forwards them to the PS2 arithmetic of softfloat_ps2.c. Without that file the NDK's IEEE routines would be used.
  - char is signed (-fsigned-char): the PS2's and the x86 builds' char; 32-bit ARM's default is unsigned.
  - ARM mode (-marm), not Thumb: addresses of functions keep bit 0 clear, as the game's tables expect.
  - ELF32 files: the post-link steps (relocation list, ET_DYN marking) read Elf32 headers and .rel.dyn/.rel.plt.
  - no libadrenotools (arm64 only): the system's Vulkan/GLES driver is used; loader.c is built with BT3_NO_ADRENOTOOLS.
  - ASTC texture-pack encoder: plain C (the NEON path of astcenc is AArch64 only).
  - the engine is installed as jniLibs/armeabi-v7a/libbt3.so and its data lists in assets/.

Environment (defaults: what port/tools/android32_toolchain.sh sets up in port/build/android32-toolchain):
    ANDROID_NDK_HOME  the NDK (r26 or newer)
    BT3_LLVM          folder with bin/clang, clang++, llvm-nm, llvm-strip (default: the NDK's prebuilt llvm)
    BT3_SYSROOT       the NDK's sysroot
    BT3_SDL3          SDL3 for armeabi-v7a: include/, lib/libSDL3.so, java/org
    BT3_GLSLC         the shader compiler (the NDK's glslc)
    BT3_JOBS          parallel compiles (default: the number of processors)
    BT3_SKELETON      1: the game's data tables blank (always: the values come from the user's disc)
    BT3_APP           the app's src/main folder (default: ../android/app/src/main next to this tree)
    BT3_ENGINE_NAME   file name of the installed engine (default libbt3.so)
"""
import base64, concurrent.futures, json, os, pathlib, re, shutil, struct, subprocess, sys

HERE = pathlib.Path(__file__).resolve().parent
ROOT = HERE.parents[1]
TC = pathlib.Path(os.environ.get("BT3_TOOLCHAIN", str(ROOT / "port/build/android32-toolchain")))
LLVM = pathlib.Path(os.environ.get("BT3_LLVM", str(TC / "llvm")))
SYSROOT = pathlib.Path(os.environ.get("BT3_SYSROOT", str(TC / "ndk/sysroot")))
CLANG_RT = pathlib.Path(os.environ.get("BT3_CLANG_RT", str(TC / "ndk/clang_rt")))
SDL3 = pathlib.Path(os.environ.get("BT3_SDL3", str(TC / "sdl3")))
GLSLC = os.environ.get("BT3_GLSLC", str(TC / "ndk/bin/glslc"))
API = os.environ.get("BT3_ANDROID_API", "29")

def supabase_config():
    """Public client configuration; never load a Supabase secret key into the game."""
    env_file = ROOT / ".env"
    values = {}
    if env_file.exists():
        for line in env_file.read_text(encoding="utf-8").splitlines():
            line = line.strip()
            if line and not line.startswith("#") and "=" in line:
                key, value = line.split("=", 1)
                values[key.strip()] = value.strip().strip('"').strip("'")
    url = values.get("BT3_SUPABASE_URL", "")
    key = values.get("BT3_SUPABASE_PUBLISHABLE_KEY", "")
    legacy_role = ""
    if key.count(".") == 2:
        try:
            payload = key.split(".")[1]
            legacy_role = json.loads(base64.urlsafe_b64decode(payload + "=" * (-len(payload) % 4))).get("role", "")
        except (ValueError, json.JSONDecodeError):
            pass
    if not url.startswith("https://") or not key or "service_role" in key or key.startswith("sb_secret_") or legacy_role == "service_role":
        return []
    return [f'-DBT3_SUPABASE_URL="{url.rstrip(chr(47))}"', f'-DBT3_SUPABASE_PUBLISHABLE_KEY="{key}"']

SUPABASE_FLAGS = supabase_config()

# the Python side of libclang for ptr32.py: the installation's own if it has one, else what the toolchain unpacked
for p in (LLVM / "lib/python3/site-packages", TC / "clang-bindings"):
    if p.exists():
        sys.path.insert(0, str(p))
os.environ["LD_LIBRARY_PATH"] = os.pathsep.join([str(LLVM / "lib"), str(pathlib.Path(GLSLC).parent), os.environ.get("LD_LIBRARY_PATH", "")])
sys.path.insert(0, str(HERE))
import portsrc, eeconst, buildkey  # noqa: E402

OUT = ROOT / "port/build/android32"
OBJ = OUT / "obj"
DATA = OUT / "obj_data"
GEN = OUT / "gen"
EXE = OUT / "libbt3.so"  # (the name the loader and plat_mem.c read its .dat/.rel/.mem by)
ENGINE_NAME = os.environ.get("BT3_ENGINE_NAME", "libbt3.so")
BASE = int(os.environ.get("BT3_ANDROID_BASE", "0x03000000"), 0)  # below an app's Java heap (0x12C00000 up): plat_mem.c

CLANG = str(LLVM / "bin/clang")
TRIPLE = f"armv7a-linux-androideabi{API}"
TARGET = [f"--target={TRIPLE}", f"--sysroot={SYSROOT}", "-marm", "-fsigned-char"]
SOFT = ["-mfloat-abi=soft", "-fno-vectorize", "-fno-slp-vectorize"]
HARD_FP = ["-mfloat-abi=softfp", "-mfpu=neon"]  # (renderer, UI, host code: hardware float is fine there)
# the game's code: the flags of undefined.py's CC, for this target
GAME = [CLANG] + TARGET + ["-std=gnu89", "-c", "-O2", "-g1", "-fno-strict-aliasing", "-ffp-contract=off", "-fcommon", "-w",
                           "-fPIE", "-fno-stack-protector", "-fno-builtin", "-fms-extensions", "-Wno-error=return-mismatch"] + SOFT + \
       ["-include", "port_libm.h", "-Iinclude", "-Iport/include", "-include", "port_compat.h"]


def run(cmd, **kw):
    return subprocess.run([str(c) for c in cmd], cwd=ROOT, capture_output=True, text=True, **kw)


# The PS2's hardware registers (0x10000000 timers/DMA, 0x12000000 GS) cannot be at those addresses in an Android process: something of the
# app already has them. As in the 64-bit build (irfix.py) the game's accesses go to two arrays inside the engine (plat_mem.c) instead.
HWLIT = re.compile(r"\b0[xX](?:10|12)[0-9a-fA-F]{6}\b")
INTTOPTR = re.compile(r"inttoptr \(i32 (\d+) to ptr\)")
HW_AREAS = ((0x10000000, 0x10010000, "gPortHwRegs", 0x10000), (0x12000000, 0x12002000, "gPortGsRegs", 0x2000))


def redirect_registers(ll):
    used = {}

    def sub_(m):
        v = int(m.group(1))
        for lo, hi, name, size in HW_AREAS:
            if lo <= v < hi:
                used[name] = size
                return f"getelementptr inbounds (i8, ptr @{name}, i32 {v - lo})"
        return m.group(0)

    ll = INTTOPTR.sub(sub_, ll)
    if used:
        decl = "".join(f"@{n} = external global [{s} x i8]\n" for n, s in used.items())
        k = ll.index("\n", ll.index("target triple")) + 1
        ll = ll[:k] + decl + ll[k:]
    return ll


def compile_ee(cmd, src, o, game_text=True):
    """undefined.compile_ee for this target: preprocess, the PS2 compiler's float constants (eeconst), compile. The game's
    pointers need no rewriting on a 32-bit target (game_text is kept for the callers' sake)."""
    pre = [a for a in cmd if a != "-c"] + ["-E", str(src)]
    r = run(pre)
    if r.returncode:
        return r
    i = pathlib.Path(str(o)[:-2] + ".i")
    i.write_text(eeconst.transform(r.stdout))
    c2, skip = [], False
    for a in cmd:  # the forced includes are already in the preprocessed text
        if skip:
            skip = False
        elif a == "-include":
            skip = True
        else:
            c2.append(a)
    if HWLIT.search(i.read_text(errors="replace")):  # the file touches the registers: through LLVM IR, where they can be redirected
        ll = pathlib.Path(str(o)[:-2] + ".ll")
        r = run([a for a in c2 if a != "-c"] + ["-S", "-emit-llvm", "-x", "cpp-output", str(i), "-o", str(ll)])
        if r.returncode == 0:
            ll.write_text(redirect_registers(ll.read_text()))
            r = run([CLANG] + TARGET + SOFT + ["-c", "-O2", "-fPIE", "-x", "ir", str(ll), "-o", str(o)])
            if r.returncode == 0 and not os.environ.get("BT3_KEEP"):
                ll.unlink(missing_ok=True)
    else:
        r = run(c2 + ["-x", "cpp-output", str(i), "-o", str(o)])
    if r.returncode == 0 and not os.environ.get("BT3_KEEP"):
        i.unlink(missing_ok=True)
    return r


def game_source(f):
    o = OBJ / (str(f.relative_to(ROOT / "src")).replace("/", "_")[:-2] + ".o")
    src, done, missing = portsrc.prepare(f)
    r = compile_ee(GAME + [f"-I{f.parent}"], src, o)
    return (o if r.returncode == 0 else None), f.name, r.stderr


def newlib_source(f):
    o = OBJ / ("nl_" + f.stem + ".o")
    cmd = [CLANG] + TARGET + ["-std=gnu89", "-c", "-O2", "-g1", "-fPIE", "-fno-strict-aliasing", "-ffp-contract=off", "-fno-builtin", "-w"] + SOFT + \
          ["-Iport/include", f"-I{f.parent}", "-include", "newlib_shim.h"]
    r = compile_ee(cmd, f, o, game_text=False)
    return (o if r.returncode == 0 else None), f.name, r.stderr


HARD = [CLANG] + TARGET + ["-c", "-O2", "-g1", "-fPIE", "-fno-strict-aliasing", "-DBT3_ANDROID=1", "-DBT3_ANDROID32=1"] + HARD_FP


def port_source(f):
    o = OBJ / ("pc_" + f.stem + ".o")
    names = ["-include", "vu0_names.h", "-DREF_VU0_EXTERN_ARITH"] if f.parent.name == "port" and f.parent.parent.name == "src" else []
    hard = f.name in ("plat_libm.c", "plat_fastvec.c")
    cmd = [CLANG] + TARGET + ["-std=gnu99", "-c", "-O2", "-g1", "-fPIE", "-fno-strict-aliasing", "-ffp-contract=off", "-fno-builtin", "-w",
                              "-fms-extensions", "-DBT3_ANDROID=1", "-DBT3_ANDROID32=1", "-Iinclude", "-Iport/include", "-Iport/src", f"-I{SDL3 / 'include'}"]
    if hard:
        cmd += HARD_FP
    else:
        cmd += SOFT + ["-DSF_FAST_CALLS", "-include", "math.h", "-include", "stdlib.h", "-include", "port_libm.h"]
    cmd += names
    if not hard and not names:
        r = compile_ee(cmd, f, o)
    else:
        r = run(cmd + [str(f), "-o", str(o)])
    return (o if r.returncode == 0 else None), f.name, r.stderr


# the build key (port/tools/buildkey.py, from BT3_BUILD_KEY in the environment): only net_sign.c is given it, so that
# the official game signs its requests to the online services (Dragon Net, Tag Team Online); [] without one
KEY = buildkey.flags()
ZW_KEY = buildkey.flags("ZW_BUILD_KEY")  # Z Warriors Online's own key (zw_net.c)


def gs_source(f):
    o = OBJ / ("gs_" + f.stem + ".o")
    key = KEY if f.name == "net_sign.c" else ZW_KEY if f.name == "zw_net.c" else []
    r = run(HARD + SUPABASE_FLAGS + ["-std=gnu99", "-Wall", "-Wno-unused", "-Wno-misleading-indentation", f"-I{GEN / 'gs'}", f"-I{SDL3 / 'include'}"] + key + [str(f), "-o", str(o)])
    return (o if r.returncode == 0 else None), f.name, r.stderr


def cxx_source(f):
    o = OBJ / ("cxx_" + f.stem + ".o")
    imgui = ROOT / "port/third_party/imgui"
    r = run([str(LLVM / "bin/clang++")] + TARGET + ["-std=c++17", "-c", "-O2", "-g1", "-fPIE", "-fno-exceptions", "-fno-rtti", "-w", "-DBT3_ANDROID=1", "-DBT3_ANDROID32=1", *HARD_FP,
                                                   f"-I{imgui}", f"-I{ROOT / 'port/src/gs'}", f"-I{GEN / 'gs'}", f"-I{SDL3 / 'include'}", str(f), "-o", str(o)])
    return (o if r.returncode == 0 else None), f.name, r.stderr


def astc_source(f):
    """ARM's astc-encoder (port/third_party/astcenc): the texture packs' ASTC copies (gs_astc.cpp), with NEON."""
    o = OBJ / ("cxx_astcenc_" + f.stem + ".o")
    r = run([str(LLVM / "bin/clang++")] + TARGET + ["-std=c++17", "-c", "-O2", "-g0", "-fPIE", "-fno-exceptions", "-fno-rtti", "-w",
                                                   "-DASTCENC_NEON=0", "-DASTCENC_NONE=1", "-DASTCENC_SSE=0", "-DASTCENC_AVX=0", "-DASTCENC_POPCNT=0",
                                                   "-DASTCENC_F16C=0", "-DASTCENC_SVE=0", str(f), "-o", str(o)])
    return (o if r.returncode == 0 else None), f.name, r.stderr


def shaders():
    """port/src/gs/shaders as SPIR-V and as source text, in the header the renderer includes (as undefined.py)."""
    gen = GEN / "gs"
    gen.mkdir(parents=True, exist_ok=True)
    # gs/net_update.c's release number (undefined.py): always "dev" here, so the game never offers to update its own
    # files; Android updates through the app's APK
    head = '/* generated by port/tools/android.py */\n#define PORT_VERSION "dev"\n'
    if not (gen / "port_version.h").exists() or (gen / "port_version.h").read_text() != head:
        (gen / "port_version.h").write_text(head)
    arrays = []
    # gsnz.frag: gs.frag without its depth output (NO_FRAG_DEPTH), for the draws that do not need it (undefined.py)
    nz = gen / "gsnz.frag"
    nz_text = (ROOT / "port/src/gs/shaders/gs.frag").read_text().replace("\n", "\n#define NO_FRAG_DEPTH\n", 1)
    if not nz.exists() or nz.read_text() != nz_text:
        nz.write_text(nz_text)
    # gswb.frag: that, and the GS's 1x sampling of a work buffer (GS_BLOCK), for the glow chain's draws (key bit 25)
    wb = gen / "gswb.frag"
    wb_text = (ROOT / "port/src/gs/shaders/gs.frag").read_text().replace("\n", "\n#define NO_FRAG_DEPTH\n#define GS_BLOCK\n", 1)
    if not wb.exists() or wb.read_text() != wb_text:
        wb.write_text(wb_text)
    sources = sorted((ROOT / "port/src/gs/shaders").glob("*.*")) + [nz, wb]
    for src in sources:
        stage = src.suffix[1:]
        name = "k" + src.stem.capitalize() + stage.capitalize() + "Spv"
        spv = gen / (src.name + ".spv")
        r = run([GLSLC, f"-fshader-stage={stage}", str(src), "-o", str(spv)])
        if r.returncode:
            print("FAILED shader", src.name, r.stderr[:300])
            continue
        arrays.append(f"static const unsigned char {name}[] = {{" + ",".join(str(b) for b in spv.read_bytes()) + "};\n")
    # gs.frag and gsnz.frag a second time without their discards (the draws that never discard; gs_gpu.c, key bit 27)
    for src, out, arr in ((ROOT / "port/src/gs/shaders/gs.frag", "gs_nd.frag.spv", "kGsNdFragSpv"), (nz, "gsnz_nd.frag.spv", "kGsnzNdFragSpv")):
        spv = gen / out
        r = run([GLSLC, "-fshader-stage=frag", "-DGS_NO_DISCARD=1", str(src), "-o", str(spv)])
        if r.returncode:
            print("FAILED shader", out, "(no discard)", r.stderr[:300])
        else:
            arrays.append(f"static const unsigned char {arr}[] = {{" + ",".join(str(b) for b in spv.read_bytes()) + "};\n")
    for src in sources:
        if src.suffix in (".vert", ".frag"):
            name = "k" + src.stem.capitalize() + src.suffix[1:].capitalize() + "Glsl"
            data = src.read_bytes() + b"\0"
            arrays.append(f"static const unsigned char {name}[] = {{" + ",".join(str(b) for b in data) + "};\n")
    (gen / "shaders.h").write_text("/* generated from port/src/gs/shaders by port/tools/android.py */\n" + "".join(arrays))
    # the side bars' two pictures (port/assets/bars), as bytes in the program (undefined.py)
    bars = "".join(f"static const unsigned char kBars{n.capitalize()}Png[] = {{" + ",".join(str(b) for b in (ROOT / "port/assets/bars" / (n + ".png")).read_bytes()) + "};\n"
                   for n in ("trim", "fill"))
    (gen / "bars_png.h").write_text("/* generated from port/assets/bars by port/tools/android.py */\n" + bars)


def compile_all():
    OBJ.mkdir(parents=True, exist_ok=True)
    DATA.mkdir(parents=True, exist_ok=True)
    shaders()
    jobs = []
    jobs += [(game_source, f) for f in portsrc.sources()]
    jobs += [(newlib_source, f) for f in sorted((ROOT / "port/third_party/newlib_libm").glob("*.c"))]
    jobs += [(port_source, f) for f in [ROOT / "src/port/vu0_a.c", ROOT / "src/port/vu0_b.c"] + sorted((ROOT / "port/src").glob("*.c"))]
    jobs.append((port_source, ROOT / "port/android/plat_aeabi_shim.c"))  # __aeabi_* -> PS2 float (this port only)
    jobs += [(gs_source, f) for f in sorted((ROOT / "port/src/gs").glob("*.c"))]
    jobs += [(cxx_source, f) for f in sorted((ROOT / "port/third_party/imgui").glob("*.cpp")) + sorted((ROOT / "port/src/gs").glob("*.cpp"))]
    jobs += [(astc_source, f) for f in sorted((ROOT / "port/third_party/astcenc").glob("*.cpp"))]
    only = os.environ.get("BT3_ONLY")  # a few files: BT3_ONLY=btl_obj,plat_mem
    if only:
        names = only.split(",")
        jobs = [j for j in jobs if any(n in j[1].name for n in names)]
    failed = []
    with concurrent.futures.ThreadPoolExecutor(int(os.environ.get("BT3_JOBS", os.cpu_count() or 2))) as ex:
        for o, name, err in ex.map(lambda j: j[0](j[1]), jobs):
            if o is None:
                failed.append(name)
                lines = [l for l in err.splitlines() if "error" in l or l.startswith("ptr32") or "Cannot select" in l]
                print("FAILED", name, "\n   ".join((lines or err.strip().splitlines() or ["?"])[:6])[:900], flush=True)
    # the game's data tables: blank (their values come from the user's disc at start) unless real ones were made
    real = sorted((ROOT / "port/build/gen/data").glob("*.s"))
    blank = os.environ.get("BT3_SKELETON") == "1" or not real
    for old in DATA.glob("*.o"):
        old.unlink()
    for f in (sorted((ROOT / "port/data").glob("*.s")) if blank else real):
        r = run([CLANG] + TARGET + ["-c", str(f), "-o", str(DATA / (f.name[:-2] + ".o"))])
        if r.returncode:
            failed.append(f.name)
            print("FAILED", f.name, r.stderr.strip()[:300])
    (DATA / "SKELETON").write_text("blank\n") if blank else (DATA / "SKELETON").unlink(missing_ok=True)
    print(f"compiled: {len(jobs) - len([n for n in failed if not n.endswith('.s')])} of {len(jobs)} sources; {len(failed)} failed")
    return not failed


def rtdir():
    """(the NDK's clang finds its own runtime libraries: nothing to fill in)"""
    return None


def link_cmd(objs, extra, out=None, base=None):
    out = out or EXE
    base = BASE if base is None else base
    return [str(LLVM / "bin/clang++")] + TARGET + [
        "-fuse-ld=lld", "-no-pie", "-nostartfiles", "-o", str(out)] + extra + objs + [
        str(SYSROOT / f"usr/lib/arm-linux-androideabi/{API}/crtbegin_so.o"),
        f"-L{SDL3 / 'lib'}", "-lSDL3", "-llog", "-landroid", "-lm", "-ldl", "-lGLESv3",
        "-static-libstdc++",
        str(SYSROOT / f"usr/lib/arm-linux-androideabi/{API}/crtend_so.o"),
        f"-Wl,--image-base={base:#x}", "-Wl,--no-dynamic-linker", "-Wl,--export-dynamic", "-Wl,--hash-style=both",
        "-Wl,-z,max-page-size=16384", "-Wl,--wrap=Progress_Main", "-Wl,--defsym=D_3BE71C=0x3BE71C",
        "-Wl,--unresolved-symbols=report-all", "-Wl,--error-limit=0", f"-Wl,-Map={EXE}.map", "-Wl,--build-id=sha1"]


def link():
    objs = [str(o) for o in sorted(OBJ.glob("*.o")) + sorted(DATA.glob("*.o"))]
    r = run(link_cmd(objs, []))
    # The initial link can report unresolved references from stale or partial
    # object sets. Never generate a stub for a symbol already defined by any
    # object in this link (notably port/src/gs/net_supabase.c).
    defined = set()
    for obj in objs:
        for line in run([LLVM / "bin/llvm-nm", "--defined-only", obj]).stdout.splitlines():
            fields = line.split()
            if len(fields) == 3:
                defined.add(fields[2])
    need = sorted(set(re.findall(r"undefined symbol: (\w+)", r.stderr)) - defined)
    lines = ['/* Generated by port/tools/android.py: one stub per symbol the Android build does not provide yet. */',
             '#include <android/log.h>', 'extern void abort(void);',
             'static void missing(const char *n) { __android_log_print(6, "bt3", "not implemented yet: %s", n); abort(); }']
    lines += [f'void {s}(void) {{ missing("{s}"); }}' for s in need]
    GEN.mkdir(parents=True, exist_ok=True)
    (GEN / "stubs.c").write_text("\n".join(lines) + "\n")
    (OUT / "stubs.txt").write_text("\n".join(need) + "\n")
    stub_o = GEN / "stubs.o"
    if need:
        s = run([CLANG] + TARGET + ["-c", "-O2", "-fPIE", str(GEN / "stubs.c"), "-o", str(stub_o)])
        if s.returncode:
            print(s.stderr[:600])
            return False
    r = run(link_cmd(objs, [str(stub_o)] if need else []))
    errs = [l for l in r.stderr.splitlines() if "error" in l]
    print(f"{len(need)} stubs; link {'OK -> ' + str(EXE.relative_to(ROOT)) if r.returncode == 0 else 'FAILED'}")
    for l in errs[:20]:
        print("  " + l[-200:])
    if r.returncode:
        return False
    state_list(EXE)  # (from this link's map, before the second link writes its own)
    # the same program linked RELOC_DELTA higher: the words that differ by exactly that are the program's own
    # addresses, which the loader moves when the program cannot be loaded at BASE (relocations())
    alt = OUT / "libbt3.alt.so"
    r = run(link_cmd(objs, [str(stub_o)] if need else [], out=alt, base=BASE + RELOC_DELTA))
    if r.returncode:
        print("second link FAILED", r.stderr[-600:])
        return False
    if not relocations(EXE, alt):
        return False
    alt.unlink()
    finish()
    return True


# The game's own variables in the program, for saving and restoring its state (online play, gs/state.c): what
# make_state.py writes from a GNU map for the PC, here from lld's. The same rule for what counts as the game's
# (plat_game too, as on the PC since the Tag Team mod: its BT4 animation layers change during a fight and a rollback
# must put them back)
# (everything but the port's renderer, sound, input and UI files and some of its pc_* files); read-only data left
# out (.data.rel.ro is made read-only by the loader after the move). Addresses as linked (BASE): the engine adds
# the move (BT3_ENGINE_BIAS).
STATE_PORT = {"headless", "mathf_pc", "plat_file", "plat_game", "plat_libm", "plat_mc", "plat_mem", "plat_sndstate", "plat_stub", "plat_sys", "softfloat_ps2",
              "vu0_a", "vu0_b", "gs_marker"}
STATE_WRITABLE = (".data", ".bss", ".sdata", ".sbss", ".tbss", ".tdata")


def state_list(exe):
    def is_game(path):
        p = pathlib.Path(path.split("(")[0])
        if p.parent == DATA:
            return True
        if p.parent != OBJ or p.name.startswith(("gs_", "cxx_", "ui", "imgui")):
            return False
        if p.name.startswith("pc_"):
            return p.stem[3:] in STATE_PORT
        return True

    ranges, others, out, marks = [], [], None, {}
    line_re = re.compile(r"^\s*([0-9a-f]+)\s+([0-9a-f]+)\s+([0-9a-f]+)\s+(\d+) (.*)$")
    for l in pathlib.Path(str(exe) + ".map").read_text(errors="replace").splitlines():
        m = line_re.match(l)
        if not m:
            continue
        rest = m.group(5)
        level = len(rest) - len(rest.lstrip(" "))
        name = rest.strip()
        if level == 0:
            out = name  # an output section
            continue
        if level > 8 and name in ("gPortResim", "gPortVBlanks"):
            marks[name] = int(m.group(1), 16)  # which program the list belongs to (state.c compares them)
        if level != 8 or out is None or not out.startswith(STATE_WRITABLE) or out.startswith(".data.rel.ro"):
            continue
        addr, size = int(m.group(1), 16), int(m.group(3), 16)
        if not size or ":(" not in name:
            continue
        (ranges if is_game(name.rsplit(":(", 1)[0]) else others).append((addr, addr + size))
    ranges.sort()
    others.sort()
    merged = []
    for a, b in ranges:  # joined over alignment gaps, never over the port's own variables (make_state.py)
        if merged and a <= merged[-1][1] + 64 and not any(x < a and y > merged[-1][1] for x, y in others):
            merged[-1][1] = max(merged[-1][1], b)
        else:
            merged.append([a, b])
    if len(marks) != 2:
        sys.exit("state list: gPortResim / gPortVBlanks are not in the map")
    head = f"0 {marks['gPortResim']:x}\n1 {marks['gPortVBlanks']:x}\n"
    pathlib.Path(str(exe) + ".mem").write_text(head + "".join(f"{a:x} {b - a:x}\n" for a, b in merged))
    print(f"state list: {len(merged)} ranges of game variables, {sum(b - a for a, b in merged):,} bytes -> {exe.name}.mem")


RELOC_DELTA = 0x10000000
SKIP_SECTIONS = {".rel.dyn", ".rel.plt", ".dynsym", ".gnu.version", ".gnu.version_r", ".gnu.version_d", ".gnu.hash", ".hash", ".dynstr", ".rela.dyn",
                 ".rela.plt", ".dynamic", ".note.android.ident", ".note.gnu.build-id"}


def elf_sections(data):
    """The section table of an ELF32 file (little endian)."""
    shoff, = struct.unpack_from("<I", data, 0x20)
    shentsize, shnum, shstrndx = struct.unpack_from("<HHH", data, 0x2E)
    raw = [struct.unpack_from("<IIIIIIIIII", data, shoff + i * shentsize) for i in range(shnum)]
    strtab = raw[shstrndx][4]
    out = {}
    for sh in raw:
        name = data[strtab + sh[0]:data.index(b"\0", strtab + sh[0])].decode()
        out[name] = {"type": sh[1], "flags": sh[2], "addr": sh[3], "off": sh[4], "size": sh[5]}
    return out


def relocations(exe, alt):
    """libbt3.so.rel: every 4-byte word of the program that holds one of its own addresses (32-bit game pointers and the
    low half of 64-bit ones: the program is below 4 GB), found by comparing two links; the loader adds the load bias to
    them. Also where the program's initialisers are: the loader calls them itself after moving (finish() hides them from
    Android's loader, which would call them before)."""
    a, b = exe.read_bytes(), alt.read_bytes()
    secs, secs_b = elf_sections(a), elf_sections(b)
    for name, sec in secs.items():  # (the allocated part must be laid out the same; names in .strtab may differ)
        if sec["flags"] & 2 and (name not in secs_b or secs_b[name]["off"] != sec["off"] or secs_b[name]["size"] != sec["size"]):
            print("relocations: the two links are laid out differently at", name)
            return False
    skip = set()
    for name in (".rel.dyn", ".rel.plt", ".rela.dyn", ".rela.plt"):  # slots Android's loader writes itself (ARM: Elf32_Rel, 8 bytes)
        sec = secs.get(name)
        if sec:
            esz = 12 if name.startswith(".rela") else 8
            for k in range(sec["size"] // esz):
                off, = struct.unpack_from("<I", a, sec["off"] + k * esz)
                skip.add(off)
    words, odd = [], 0
    for name, sec in secs.items():
        if not (sec["flags"] & 2) or sec["type"] == 8 or name in SKIP_SECTIONS:  # allocated, with bytes in the file
            continue
        for k in range(0, sec["size"] - 3, 4):
            o = sec["off"] + k
            x, = struct.unpack_from("<I", a, o)
            y, = struct.unpack_from("<I", b, o)
            if x == y:
                continue
            va = sec["addr"] + k
            if (y - x) & 0xFFFFFFFF == RELOC_DELTA and va not in skip and va - 4 not in skip:
                words.append(va)
            elif va not in skip and va - 4 not in skip:
                odd += 1
                if odd <= 20:
                    print(f"  odd word at {va:#x} ({name}): {x:#010x} -> {y:#010x}")
    if odd:
        print(f"relocations: {odd} words differ by something else than the move (not moved)")
    init = secs.get(".init_array", {"addr": 0, "size": 0})
    rel = bytearray(b"BT3R" + struct.pack("<IIIII", 1, BASE, len(words), init["addr"], init["size"]))
    for w in words:
        rel += struct.pack("<I", w)
    pathlib.Path(str(exe) + ".rel").write_bytes(rel)
    print(f"relocations: {len(words)} words -> {exe.name}.rel")
    return True


def nm(path):
    syms = {}
    for l in run([LLVM / "bin/llvm-nm", "--defined-only", str(path)]).stdout.splitlines():
        p = l.split()
        if len(p) == 3:
            syms[p[2]] = int(p[0], 16)
    return syms


def file_offset(exe, addr):
    """Offset in the file of a virtual address, from the program headers (ELF32)."""
    data = exe.read_bytes()
    phoff, = struct.unpack_from("<I", data, 0x1C)
    phentsize, phnum = struct.unpack_from("<HH", data, 0x2A)
    for i in range(phnum):
        p_type, p_offset, p_vaddr, p_paddr, p_filesz = struct.unpack_from("<IIIII", data, phoff + i * phentsize)
        if p_type == 1 and p_vaddr <= addr < p_vaddr + p_filesz:
            return p_offset + addr - p_vaddr
    raise SystemExit(f"address {addr:#x} is not in the file")


def finish():
    """After the link: the list of the game's data (make_dat.py, from the symbol table instead of a GNU map) when the
    data tables are blank, and the ELF type changed to a shared object for Android's loader."""
    syms = nm(EXE)
    image = bytearray(EXE.read_bytes())
    if (DATA / "SKELETON").exists():
        where, checksum = {}, None
        for l in (ROOT / "port/data/index.txt").read_text().splitlines():
            p = l.split()
            if len(p) == 3 and not l.startswith("#"):
                where[p[0]] = (int(p[1]), int(p[2], 16))
            elif len(p) == 2 and p[0] == "checksum":
                checksum = int(p[1], 16)
        records = []
        for name in sorted(where):
            which, so = where[name]
            text = (ROOT / "port/data" / (name + ".s")).read_text().splitlines()
            # where the object's data starts: the first label's address less what the file puts before that label
            first, before = None, 0
            for l in text:
                if re.match(r"^[A-Za-z_.$][\w.$]*:$", l.strip()):
                    first = l.strip()[:-1]
                    break
                p = l.split()
                if p and p[0] in (".space", ".zero"):
                    before += int(p[1])
                elif p and p[0] == ".long":
                    before += 4
            if first is None or first not in syms:
                raise SystemExit(f"{name}: its first label is not in the program")
            start, off = syms[first] - before, 0
            for l in text:
                p = l.split()
                if not p or p[0].startswith("#"):
                    continue
                if p[0] == ".space":
                    records.append((start + off, which, so + off, int(p[1])))
                    off += int(p[1])
                elif p[0] == ".zero":
                    off += int(p[1])
                elif p[0] == ".long":
                    off += 4
        dat = bytearray(b"BT3D" + struct.pack("<IQ", len(records), checksum))
        for r in records:
            dat += struct.pack("<IIII", *r)
        pathlib.Path(str(EXE) + ".dat").write_bytes(dat)
        k = file_offset(EXE, syms["gPortDataStripped"])
        image[k:k + 4] = struct.pack("<I", 1)
        print(f"data list: {len(records)} records -> {EXE.name}.dat")
    dyn = elf_sections(bytes(image))[".dynamic"]
    for k in range(dyn["size"] // 8):  # DT_INIT_ARRAY(SZ) -> tags Android's loader ignores: the loader calls them (relocations())
        tag, = struct.unpack_from("<i", image, dyn["off"] + k * 8)  # (Elf32_Dyn: 4-byte tag, 4-byte value)
        if tag in (25, 27):
            struct.pack_into("<i", image, dyn["off"] + k * 8, 0x6FFFF000 + tag)
    struct.pack_into("<H", image, 0x10, 3)  # e_type: ET_EXEC -> ET_DYN (loaded at its own addresses, android/app/src/main/cpp)
    EXE.write_bytes(image)


# the app's folder: the repository's android/ beside this tree (this tree is the repository's root), or BT3_APP
APP = pathlib.Path(os.environ["BT3_APP"]) if os.environ.get("BT3_APP") else \
    (ROOT.parent / "android/app/src/main" if (ROOT.parent / "android/app/src/main").exists() else ROOT / "android/app/src/main")


ADRENO = ROOT / "port/third_party/libadrenotools"
ADRENO_HOOKS = ["hook_impl", "main_hook", "file_redirect_hook", "gsl_alloc_hook"]


def adrenotools():
    """libadrenotools (custom Vulkan drivers) is arm64 only: nothing to build on 32-bit."""
    print("adrenotools: skipped (arm64 only); the system's GPU driver is used")
    return True


def loader():
    """libmain.so, the part SDL's activity starts (android/app/src/main/cpp/loader.c), without libadrenotools."""
    r = run([str(LLVM / "bin/clang++")] + TARGET + ["-shared", "-fPIC", "-O2", "-Wall", "-DBT3_NO_ADRENOTOOLS=1", "-x", "c", str(APP / "cpp/loader.c"), "-x", "none",
                                "-o", str(OUT / "libmain.so"), "-static-libstdc++", "-llog", "-ldl", "-landroid", "-Wl,--build-id=sha1"])
    print("loader:", "OK" if r.returncode == 0 else "FAILED\n" + r.stderr[:1500])
    return r.returncode == 0


def install():
    """The engine's files into the app: the libraries for the APK, the data list as an asset."""
    jni = APP / "jniLibs/armeabi-v7a"
    jni.mkdir(parents=True, exist_ok=True)
    ndk = os.environ.get("ANDROID_NDK_HOME") or os.environ.get("ANDROID_NDK_LATEST_HOME") or ""
    strip = next((str(p) for p in [LLVM / "bin/llvm-strip", pathlib.Path(ndk) / "toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip"]
                  if ndk or p == LLVM / "bin/llvm-strip" if p.exists()), None)
    for f in [EXE, OUT / "libmain.so", SDL3 / "lib/libSDL3.so"]:
        shutil.copy(f, jni / (ENGINE_NAME if f == EXE else f.name))
        if f != EXE and strip:  # the debug sections out of the others (SDL3 alone is 12 MB with them); the engine keeps its own
            run([strip, "--strip-debug", str(jni / f.name)])
    assets = APP / "assets"
    assets.mkdir(parents=True, exist_ok=True)
    if pathlib.Path(str(EXE) + ".dat").exists():
        shutil.copy(str(EXE) + ".dat", assets / "libbt3.so.dat")
    if pathlib.Path(str(EXE) + ".rel").exists():
        shutil.copy(str(EXE) + ".rel", assets / "libbt3.so.rel")
    if pathlib.Path(str(EXE) + ".mem").exists():
        shutil.copy(str(EXE) + ".mem", assets / "libbt3.so.mem")
    # the files the engine reads beside itself (the app copies them into the game folder, GameActivity): the fonts of
    # its list (menu_text.c: fonts/fonts.tsv) and the pictures of the online screens (gs_draw.c: tbo/ui)
    eng = assets / "engine"
    if eng.exists():
        shutil.rmtree(eng)
    if (ROOT / "port/third_party/fonts").exists():
        shutil.copytree(ROOT / "port/third_party/fonts", eng / "fonts", ignore=shutil.ignore_patterns("*.txt", "LICENSE*", "OFL*"))
    if (ROOT / "port/tbo/ui").exists():
        shutil.copytree(ROOT / "port/tbo/ui", eng / "tbo/ui", ignore=shutil.ignore_patterns("*.md", *([] if os.environ.get("BT3_KEEP_FILMS") else ["*.mpg"])))
    # the script mods' examples (gs/mods.c reads mods/<name>/mod.lua beside the game: the app copies them there, each
    # switched off until the player switches it on in F1 > Mods; the player's own mods are never touched)
    if (ROOT / "port/examples/mods").exists():
        shutil.copytree(ROOT / "port/examples/mods", eng / "mods", ignore=shutil.ignore_patterns("*.md"))
    # the PC port's text catalogs (0.1.37: menu_translation.c reads translations/labels/en.json and the others there)
    if (ROOT / "port/translations").exists():
        shutil.copytree(ROOT / "port/translations", eng / "translations")
    # the third parties' licences, for the app's About page (SettingsScreen: Licences)
    notices = [("Dragon Rage (AGPL-3.0; android/ also MIT)", ROOT / "LICENSE"), ("SDL3", ROOT / "port/licenses/SDL.txt"),
               ("sse2neon", ROOT / "bt2/runtime/platform/sse/LICENSE.sse2neon"),
               ("AMD FidelityFX Super Resolution 1", ROOT / "port/src/gs/shaders/ffx/LICENSE-FidelityFX-FSR.txt"),
               ("Snapdragon Game Super Resolution", ROOT / "port/src/gs/shaders/ffx/LICENSE-Snapdragon-GSR.txt"),
               ("Credits of the online screens' pictures (buttons: pluantoine, CC BY 4.0)", ROOT / "port/tbo/ui/CREDITS.md"),
               # BT4 and BT2 (libbt4.so, libbt4gsx.so, libbt2.so): Nominum, PCSX2 / ARMSX2, BT3-Recomp / PS2Recomp,
               # dbz-bt4-recomp, FFmpeg, rcheevos, BT2 Recomp, and the GNU texts they point to
               ("Nominum Render, PCSX2 / ARMSX2, BT3-Recomp / PS2Recomp, dbz-bt4-recomp, FFmpeg, BT2 Recomp",
                ROOT / "port/licenses/bundled-gpl.txt"),
               ("rcheevos", ROOT / "port/licenses/rcheevos.txt"),
               ("GNU General Public License, version 3", ROOT / "port/licenses/GPL-3.0.txt"),
               ("GNU Lesser General Public License, version 2.1", ROOT / "port/licenses/LGPL-2.1.txt")]
    for folder in sorted((ROOT / "port/third_party").rglob("*")):
        if folder.name in ("LICENSE", "LICENSE.txt", "LICENCE.md", "COPYING.NEWLIB", "OFL.txt"):
            notices.append((folder.parent.relative_to(ROOT / "port/third_party").as_posix(), folder))
    with open(assets / "licenses.txt", "w", encoding="utf-8") as out:
        for name, path in [n for n in notices if n[1].is_file()]:
            out.write(f"===== {name} =====\n\n{path.read_text(encoding='utf-8', errors='replace').strip()}\n\n")
    java = SDL3 / "java/org"
    if java.exists():
        shutil.copytree(java, APP / "java/org", dirs_exist_ok=True)
        # Fix two SDL3 Android gamepad edge cases: composite SOURCE_JOYSTICK bitmask check and mid-session hotplug refresh.
        scm = APP / "java/org/libsdl/app/SDLControllerManager.java"
        if scm.exists():
            txt = scm.read_text(encoding="utf-8")
            txt = txt.replace(
                "if (event.getSource() == InputDevice.SOURCE_JOYSTICK)",
                "if ((event.getSource() & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK)",
            )
            old_joy = "            SDLJoystick joystick = getJoystick(event.getDeviceId());\n            if (joystick != null) {"
            new_joy = (
                "            SDLJoystick joystick = getJoystick(event.getDeviceId());\n"
                "            if (joystick == null && SDLControllerManager.isDeviceSDLJoystick(event.getDeviceId())) {\n"
                "                pollInputDevices();\n"
                "                joystick = getJoystick(event.getDeviceId());\n"
                "            }\n"
                "            if (joystick != null) {"
            )
            if old_joy in txt:
                txt = txt.replace(old_joy, new_joy, 1)
            scm.write_text(txt, encoding="utf-8")
    print("installed into", jni)
    return True


def main():
    args = sys.argv[1:] or ["compile", "link", "loader", "install"]
    ok = True
    if "compile" in args:
        ok = compile_all()
    if "link" in args and (ok or os.environ.get("BT3_LINK_ANYWAY")):
        ok = link()
    if "loader" in args and ok:
        ok = loader()
    if "install" in args and ok:
        ok = install()
    sys.exit(0 if ok else 1)


if __name__ == "__main__":
    main()
