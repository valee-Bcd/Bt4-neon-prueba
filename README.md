# BT3 Neon

Budokai Tenkaichi 3 (USA, SLUS-21678) para **Android de 32 bits (armeabi-v7a)**, con interfaz, controles táctiles y ajustes propios.

## Qué trae
- Pantalla **JUGAR**: la primera vez importás tu ISO (una sola vez); después queda el botón JUGAR azul neón.
- **Ajustes**: perfiles (Ahorro / Equilibrado / Calidad / Plano), **salto de cuadros** (apagado, 1, 2, 3 o automático), resolución interna,
  modo ligero, movimiento suave, **sombras on/off**, **personajes planos**, cada efecto visual por separado, texturas, filtro, API gráfica,
  controles táctiles (opacidad y tamaño), sonido e idioma.
- Pestaña **Mods**: el lugar ya está, todavía no hace nada.
- **Acerca de**: créditos y licencia. Botón **Ver registro del juego** para reportar fallos.
- Controles táctiles propios (stick flotante, rombo de botones, hombros, START/SELECT, MENU).
- El juego corre en un hilo con 16 MB de pila (como en la versión de 64 bits).
- La app se firma siempre con la misma clave (`android/debug.keystore`): cada APK nuevo se instala **encima** del anterior sin borrar los datos importados.

## Cómo compilar (sin PC)
1. Creá un repositorio en GitHub y subí **todo el contenido** de esta carpeta (con Codespaces: subí el zip, `unzip`, `cp -r BT3-Neon/. .` y `git push`).
2. Entrá a **Actions → "BT3 Neon (32-bit APK)" → Run workflow**.
3. Cuando termine, bajá el artefacto **BT3-Neon-apk** (el APK) y, si algo falló, **BT3-Neon-logs**.

## Cómo compilar (PC Linux/WSL)
```
export ANDROID_NDK_HOME=/ruta/al/ndk          # r26 o r27
sh port/tools/android32_toolchain.sh
BT3_SKELETON=1 python3 port/tools/android32.py
cd android && ./gradlew assembleDebug          # APK en app/build/outputs/apk/debug/
```

## Antes de publicar
- Poné tu nombre en `AUTHOR` y tu enlace en `SOURCE_URL` (`android/app/src/main/java/com/bt3neon/app/ui/Tabs.kt`).
- Conservá `NOTICE.md` y la licencia AGPL-3.0.

## Estado: nunca se probó en un celular
Escrito leyendo código, sin dispositivo para probarlo. Esperá errores. El registro del motor se ve desde la app (JUGAR → **Ver registro del juego**).
Limitaciones: sin drivers GPU personalizados, sin online, solo el OpenGL ES/Vulkan del sistema; el modo "Plano" quita la capa de sombreado y las
sombras, los personajes siguen con sus texturas.
