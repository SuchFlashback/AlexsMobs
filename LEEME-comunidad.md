# Alex's Mobs para la comunidad

Nuestro port de **Alex's Mobs** a NeoForge 1.21.1 (rama local `polish-1.21.1`, commit `108a196` + cambios sin commit desde la `lab3`). Resumen de las versiones anteriores a la `lab12`: `docs/laboratorio.md`, «Ports de Alex's».

## Compilar
```
JAVA_HOME=../../tools/jdk-21.0.12.1+1 ./gradlew build --no-daemon --offline
```
(desde esta carpeta; ~1 min con la caché hecha, 4–5 min la primera vez). Sale `build/libs/alexsmobs-1.22.9.jar`. Copiarlo a `../dist/` como `alexsmobs-1.22.9-comunidad-labN-neoforge-1.21.1.jar` (y su hash a `SHA256SUMS.txt`); cuando se apruebe, a `../../neo/local-mods/` como `alexsmobs-1.22.9-comunidad-neoforge-1.21.1.jar` (quitando el anterior).

## Versiones
- `lab11` (16/12, 09:10): instalada en `neo/local-mods/`. Oso con nieve, crash del aguará guazú con la última manzana, elefante de comerciante que no desaparece atado o montado, aguará guazú domesticable (`docs/laboratorio.md`).
- `lab12` (16/12): como la `lab11` y **el leopardo de las nieves ya no aumenta lo que suelta un jugador**. `ServerEvents.onEntityDrops` imita el botín +2 del leopardo (sumando 0–2 a cada pila no llena de lo que suelta su víctima) y lo hacía también con los jugadores: quien moría por un leopardo recuperaba del cadáver (Corpse) pilas aumentadas. Ahora se salta si la víctima es un `Player`. Solo del servidor. Mismas clases que la `lab11`; solo cambia `ServerEvents`. `../dist/alexsmobs-1.22.9-comunidad-lab12-neoforge-1.21.1.jar`, **sin instalar ni probar en el juego**, sin commit.
