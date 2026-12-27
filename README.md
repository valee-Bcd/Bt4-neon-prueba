# BT3 Neon

Budokai Tenkaichi 3 (USA, SLUS-21678) para **Android de 32 bits (armeabi-v7a)**, con interfaz, controles táctiles y ajustes propios.

## Qué trae
- Pantalla **JUGAR**: la primera vez importás tu ISO (una sola vez); después queda el botón JUGAR azul neón.
- **Ajustes**: perfiles (Ahorro / Equilibrado / Calidad / Plano), **salto de cuadros** (apagado, 1, 2, 3 o automático), resolución interna,
  modo ligero, movimiento suave, **sombras on/off**, **personajes planos**, cada efecto visual por separado, texturas, filtro, API gráfica,
  controles táctiles (opacidad y tamaño), sonido e idioma.
- Pestaña **Mods**: el lugar ya está, todavía no hace nada.
- **Acerca de**: créditos y licencia. Botón **Ver registro del juego** para reportar fallos.
- Controles táctiles con el diseño de Dragon Rage (DFD), en violeta: distribución del juego o clásica, editor para mover y cambiar el tamaño de cada botón, perfiles de ajuste y vibración.
- Interfaz violeta con el ícono de tu propia imagen. Autor: Valee.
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
- Poné tu enlace en `SOURCE_URL` (`android/app/src/main/java/com/bt3neon/app/ui/Tabs.kt`); el autor (Valee) ya está en `AUTHOR`.
- Conservá `NOTICE.md` y la licencia AGPL-3.0.

## Dispositivo de prueba
Galaxy A11 (SM-A115M): Snapdragon 450, 2,8 GB de RAM (con poca libre), Android 12, núcleo 4.9 de 64 bits con usuario de 32, OpenGL ES 3.2. Con poca RAM libre, cerrá otras apps antes de jugar; con poco almacenamiento libre la app avisa en JUGAR.

## Primero los menús, después los combates
Los ajustes iniciales (y los de cualquier instalación que se actualice a esta versión) son el perfil **Menús**: 0.5x, sin efectos, sin sombras,
personajes planos, modo ligero. El objetivo de esta etapa es llegar a los menús aunque sea a pocos cuadros por segundo; los combates se afinan después.
Ajustes → Rendimiento tiene los demás perfiles. Si algo falla, activá Ajustes → Datos del juego → **Registro detallado** y repetí la prueba.

## Estado: se probó en un celular real (Galaxy A11, 32 bits)
El motor carga, se reubica, reserva su memoria y llega al arranque del juego. Lo que sigue (dibujo, audio, entrada) se va corrigiendo con el registro.
Escrito leyendo código, sin dispositivo para probarlo. Esperá errores. El registro del motor se ve desde la app (JUGAR → **Ver registro del juego**).
Limitaciones: sin drivers GPU personalizados, sin online, solo el OpenGL ES/Vulkan del sistema; el modo "Plano" quita la capa de sombreado y las
sombras, los personajes siguen con sus texturas.
