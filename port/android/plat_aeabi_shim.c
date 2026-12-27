/*
 * ARM EABI soft-float entry points -> the port's PS2 float model (android armeabi-v7a).
 *
 * The game's code is built with software float. GCC on x86 turns a float operation into a call to __addsf3,
 * __mulsf3, ... and port/src/softfloat_ps2.c (floats) and port/src/plat_libm.c (doubles) define those names to
 * get PS2 arithmetic. clang for ARM EABI calls other names (__aeabi_fadd, __aeabi_fmul, ...), so without this
 * file the NDK's compiler-rt would supply IEEE arithmetic and the simulation would drift from the PS2 / PC build.
 *
 * Compile like the other software-float port sources (-mfloat-abi=soft). Nothing here uses a float type: values
 * travel as uint32_t / uint64_t, exactly as in softfloat_ps2.c.
 *
 * Comparisons: GCC's __ltsf2 family returns <0, 0, >0; the AEABI __aeabi_fcmp* family returns 1 or 0.
 */
#include <stdint.h>

uint32_t __addsf3(uint32_t, uint32_t);
uint32_t __subsf3(uint32_t, uint32_t);
uint32_t __mulsf3(uint32_t, uint32_t);
uint32_t __divsf3(uint32_t, uint32_t);
int __eqsf2(uint32_t, uint32_t);
int __ltsf2(uint32_t, uint32_t);
int __lesf2(uint32_t, uint32_t);
int __gesf2(uint32_t, uint32_t);
int __gtsf2(uint32_t, uint32_t);
int __unordsf2(uint32_t, uint32_t);
int32_t __fixsfsi(uint32_t);
uint32_t __fixunssfsi(uint32_t);
uint32_t __floatsisf(int32_t);
uint32_t __floatunsisf(uint32_t);
uint64_t __extendsfdf2(uint32_t);
uint32_t __truncdfsf2(uint64_t);

uint64_t __adddf3(uint64_t, uint64_t);
uint64_t __subdf3(uint64_t, uint64_t);
uint64_t __muldf3(uint64_t, uint64_t);
uint64_t __divdf3(uint64_t, uint64_t);
int __eqdf2(uint64_t, uint64_t);
int __ltdf2(uint64_t, uint64_t);
int __ledf2(uint64_t, uint64_t);
int __gedf2(uint64_t, uint64_t);
int __gtdf2(uint64_t, uint64_t);
int __unorddf2(uint64_t, uint64_t);
int32_t __fixdfsi(uint64_t);
uint32_t __fixunsdfsi(uint64_t);
uint64_t __floatsidf(int32_t);
uint64_t __floatunsidf(uint32_t);

/* single precision */
uint32_t __aeabi_fadd(uint32_t a, uint32_t b) { return __addsf3(a, b); }
uint32_t __aeabi_fsub(uint32_t a, uint32_t b) { return __subsf3(a, b); }
uint32_t __aeabi_frsub(uint32_t a, uint32_t b) { return __subsf3(b, a); }
uint32_t __aeabi_fmul(uint32_t a, uint32_t b) { return __mulsf3(a, b); }
uint32_t __aeabi_fdiv(uint32_t a, uint32_t b) { return __divsf3(a, b); }
int __aeabi_fcmpeq(uint32_t a, uint32_t b) { return __eqsf2(a, b) == 0; }
int __aeabi_fcmplt(uint32_t a, uint32_t b) { return __ltsf2(a, b) < 0; }
int __aeabi_fcmple(uint32_t a, uint32_t b) { return __lesf2(a, b) <= 0; }
int __aeabi_fcmpge(uint32_t a, uint32_t b) { return __gesf2(a, b) >= 0; }
int __aeabi_fcmpgt(uint32_t a, uint32_t b) { return __gtsf2(a, b) > 0; }
int __aeabi_fcmpun(uint32_t a, uint32_t b) { return __unordsf2(a, b); }
int32_t __aeabi_f2iz(uint32_t a) { return __fixsfsi(a); }
uint32_t __aeabi_f2uiz(uint32_t a) { return __fixunssfsi(a); }
uint32_t __aeabi_i2f(int32_t v) { return __floatsisf(v); }
uint32_t __aeabi_ui2f(uint32_t v) { return __floatunsisf(v); }
uint64_t __aeabi_f2d(uint32_t a) { return __extendsfdf2(a); }

/* double precision (host arithmetic through plat_libm.c, as on the other builds) */
uint64_t __aeabi_dadd(uint64_t a, uint64_t b) { return __adddf3(a, b); }
uint64_t __aeabi_dsub(uint64_t a, uint64_t b) { return __subdf3(a, b); }
uint64_t __aeabi_drsub(uint64_t a, uint64_t b) { return __subdf3(b, a); }
uint64_t __aeabi_dmul(uint64_t a, uint64_t b) { return __muldf3(a, b); }
uint64_t __aeabi_ddiv(uint64_t a, uint64_t b) { return __divdf3(a, b); }
int __aeabi_dcmpeq(uint64_t a, uint64_t b) { return __eqdf2(a, b) == 0; }
int __aeabi_dcmplt(uint64_t a, uint64_t b) { return __ltdf2(a, b) < 0; }
int __aeabi_dcmple(uint64_t a, uint64_t b) { return __ledf2(a, b) <= 0; }
int __aeabi_dcmpge(uint64_t a, uint64_t b) { return __gedf2(a, b) >= 0; }
int __aeabi_dcmpgt(uint64_t a, uint64_t b) { return __gtdf2(a, b) > 0; }
int __aeabi_dcmpun(uint64_t a, uint64_t b) { return __unorddf2(a, b); }
int32_t __aeabi_d2iz(uint64_t a) { return __fixdfsi(a); }
uint32_t __aeabi_d2uiz(uint64_t a) { return __fixunsdfsi(a); }
uint64_t __aeabi_i2d(int32_t v) { return __floatsidf(v); }
uint64_t __aeabi_ui2d(uint32_t v) { return __floatunsidf(v); }
uint32_t __aeabi_d2f(uint64_t a) { return __truncdfsf2(a); }

/*
 * 64-bit integer <-> float conversions that the port defines itself (plat_libm.c, softfloat_ps2.c). The compiler calls the ARM EABI
 * names, whose compiler-rt versions live in the same objects as the GCC names: without these the linker takes those objects and
 * stops at "duplicate symbol".
 */
int64_t __fixdfdi(uint64_t);
uint64_t __fixunsdfdi(uint64_t);
uint64_t __floatdidf(int64_t);
uint64_t __floatundidf(uint64_t);
uint32_t __floatundisf(uint64_t);

uint64_t __aeabi_l2d(int64_t v) { return __floatdidf(v); }
uint64_t __aeabi_ul2d(uint64_t v) { return __floatundidf(v); }
int64_t __aeabi_d2lz(uint64_t a) { return __fixdfdi(a); }
uint64_t __aeabi_d2ulz(uint64_t a) { return __fixunsdfdi(a); }
uint32_t __aeabi_ul2f(uint64_t v) { return __floatundisf(v); }
