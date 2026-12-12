# Sin Lag ⚡

App Android (Kotlin + Jetpack Compose) con motor nativo en C++ para quitarle el lag al teléfono.
No es un "booster" de mentira que solo muestra animaciones: cada botón ejecuta un cambio real en el sistema.

## Descargar e instalar

1. Entra en **Releases → "Sin Lag (última versión)"** de este repositorio desde el celular y descarga `SinLag.apk`
   (lo compila GitHub Actions automáticamente en cada cambio).
2. Ábrelo y permite "instalar apps desconocidas" cuando Android lo pida.

## Los 3 niveles de poder

Android no deja que una app normal toque el sistema. Por eso Sin Lag tiene tres niveles:

| Nivel | Cómo se activa | Qué desbloquea |
|---|---|---|
| Básico | Nada | Diagnóstico, cerrar procesos en segundo plano, limpieza de archivos basura |
| Medio | `adb shell pm grant com.sinlag.app android.permission.WRITE_SECURE_SETTINGS` desde un PC | Animaciones 0.5x/0x, desactivar "No conservar actividades" |
| **Máximo (recomendado)** | Instalar **Shizuku** (Play Store) y activarlo con Depuración inalámbrica | Todo lo anterior **+** limpiar la caché de TODAS las apps (Instagram incluida) sin cerrar sesión, compilar apps con ART, TRIM del almacenamiento, forzar la máxima tasa de refresco, restringir apps en segundo plano, modo de rendimiento fijo |

Shizuku no es root: da los mismos permisos que un PC con ADB y se desactiva al reiniciar (lo vuelves a activar en 30 s).

## Qué hace "OPTIMIZAR AHORA"

1. Cierra los procesos en segundo plano de todas las apps (respeta el launcher y el teclado).
2. *(Shizuku)* `pm trim-caches` → vacía la caché de todas las apps. **Lo que más ayuda con los videos de Instagram.**
3. *(Shizuku)* `am kill-all` → cierra todos los procesos en caché.
4. *(Shizuku)* Apaga la búsqueda constante de Wi-Fi/Bluetooth.
5. *(Shizuku)* Fija la pantalla a la tasa máxima de Hz.
6. *(Shizuku)* `sm idle-maint run` → TRIM y mantenimiento del almacenamiento.
7. *(ADB/Shizuku)* Animaciones a 0.5x y desactiva "No conservar actividades".

Además, en **Avanzado**: "Compilar todas las apps" (`cmd package bg-dexopt-job`), muy útil si el lag empezó tras una actualización.
Todo se puede deshacer con **"Restaurar todo a como venía de fábrica"**.

## Motor C++ (`app/src/main/cpp/engine.cpp`)

- Lee `/proc/meminfo` y las frecuencias de CPU desde `/sys`.
- Escanea el almacenamiento **en paralelo** (un hilo por carpeta principal) buscando caché, miniaturas, temporales,
  papelera, APKs, carpetas vacías y archivos de más de 100 MB.
- Borra con `nftw` y se niega a tocar nada fuera de `/storage/emulated/0/…` (nunca la raíz, nunca `Android/data`).

## Botón en Ajustes rápidos

Baja la barra de notificaciones → editar → arrastra **"Sin Lag Boost"**. Un toque libera RAM (y caché si Shizuku está activo).

## Lo que ninguna app puede arreglar

Si después de esto sigue lento, la causa suele ser física:
- **Batería gastada**: Android baja la CPU para no apagarse. Revisa la salud de la batería.
- **Calor**: funda gruesa, usar el teléfono mientras carga.
- **Almacenamiento lleno**: por debajo del 10% libre todo va lento. Mueve fotos/videos a la nube o al PC.
- **Instagram en sí**: actualízalo; en Ajustes de Instagram → *Uso de datos* desactiva "Usar menos datos móviles"
  y sube la calidad solo si tu red aguanta.
- Último recurso: copia de seguridad + restablecer de fábrica.

## Compilar tú mismo

Android Studio → abrir la carpeta → Run. Requiere NDK (Android Studio lo descarga solo).
