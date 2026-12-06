# Espacio — widget de almacenamiento

App Android propia (sin anuncios, sin servicios de red) con un **widget de
pantalla de inicio** que muestra, en **barras horizontales**, el estado de:

- **Almacenamiento** interno (partición de datos)
- **RAM**
- **Swap / zram** (útil en el T‑1000 por el tema de presión de memoria / lmkd)

Estética **cyberpunk**: fondo **transparente**, tipografía monoespaciada con
glow neón. Cada barra muestra el **% usado** y los **GB libres / total**, y
cambia de color: **cyan** &lt; 75 %, **magenta** ≥ 75 %, **rojo neón** ≥ 90 %
(detalle en violeta). Tocar el widget lo actualiza al instante; además se
refresca solo cada 30 min.

## Por qué propia

Las apps de la Play Store con widget de espacio o traen anuncios, o bloquean
el detalle en la versión paga. Esta no: lee todo con APIs estándar y **sin
permisos especiales**:

- Almacenamiento: `StatFs` sobre `Environment.getDataDirectory()`.
- RAM: `ActivityManager.MemoryInfo`.
- Swap/zram: parseo de `/proc/meminfo` (`SwapTotal` / `SwapFree`, world‑readable).

## Datos

- Paquete: `ar.t1000.espacio`
- minSdk 28 · targetSdk 34 · sin dependencias (solo framework, sin AndroidX)
- Un solo `AppWidgetProvider` que dibuja un `Bitmap` con `Canvas` y lo mete en
  un `RemoteViews` (ImageView). La `MainActivity` es solo ayuda + botón de
  refresco.

## Compilar

Con Android SDK + JDK 17:

```sh
./gradlew assembleDebug        # genera app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

El build *debug* se firma con la debug keystore, suficiente para instalar por
adb. Para un APK *release* firmado, agregar `signingConfigs` en
`app/build.gradle`.

## Agregar el widget

Mantener presionada la pantalla de inicio → **Widgets** → **Espacio** →
arrastrar. Redimensionable.
