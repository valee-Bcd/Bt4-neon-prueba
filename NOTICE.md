# BT3 Neon — avisos y créditos

BT3 Neon (interfaz, controles táctiles, ajustes y adaptación a 32 bits) es una obra derivada y se distribuye bajo la
**GNU Affero General Public License v3.0** (`LICENSE`). Si distribuís la app, publicá su código fuente completo con la misma licencia.

Está construida sobre el trabajo de otros, que hay que seguir nombrando (también dentro de la app, pestaña ACERCA DE):

- **Dragon Rage — DFD (dfdx047)**: la app de Android y la capa de plataforma del motor (carga del motor, dibujo, entrada).
  Esta versión parte de ese proyecto. Su README original está en `docs/upstream/`.
  Los controles táctiles (`android/app/src/main/java/com/bt3neon/app/touch/`) son su diseño y su código (AGPL-3.0), con el paquete renombrado y los colores cambiados a violeta; cada archivo lo dice en su primera línea.
- **Tenkaichi3Decomp — z3xox**: la decompilación de Budokai Tenkaichi 3 y su port de PC (el código del juego, en `src/` y `port/`).

Las bibliotecas de terceros (SDL3, Dear ImGui, miniaudio, Lua, astcenc, xBRZ, miniz, monocypher, xxHash, ...) están en
`port/third_party/`, cada una con su licencia.

El proyecto no incluye ningún dato del juego: hace falta tu propia copia. Dragon Ball y Budokai Tenkaichi son marcas de sus dueños.
