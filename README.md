# Estudio Vocal

App Android para grabar y producir voces por pistas: grabación sobre guía (piano, base y click), calibración de latencia, edición de tomas, armonización y exportación. Funciona sin cuenta y sin conexión a Internet.

Una sesión comienza con cuatro voces y el Click. En **Añadir pista** puedes sumar Voz 5, Piano o Base. **Mejorar Voz** analiza y procesa todas las tomas de la pista en un paso reversible. En **Ajustes musicales** puedes marcar el tempo a toques, elegir el compás, configurar la cuenta previa y cambiar o desactivar la reducción del 20 % de las voces de apoyo.

Piano ofrece los siete acordes de la tonalidad en cifrado americano y conserva las notas de sesiones anteriores. Efectos reúne las opciones Limpiar, Afinar y Armonía, con una vista de las pistas de destino antes de crear voces nuevas. Exportar permite revisar el nombre, la duración y el tamaño estimado del MP3 o WAV antes de guardar. Proyecto conserva la sesión editable en un ZIP.

La interfaz está escrita en Kotlin (AndroidX) y el motor de audio en C++ con Oboe. La guía de uso completa está en [LEEME.txt](LEEME.txt) y las licencias de terceros en [COMPONENTES.txt](COMPONENTES.txt).

## Requisitos

- Android 9 o posterior (ARM64 y ARM de 32 bits)
- Android Studio con su JDK, Android SDK y NDK/CMake

## Clonar

Las bibliotecas nativas están como submódulos de git:

```powershell
git clone --recurse-submodules <url-del-repo>
```

Si ya clonaste sin submódulos: `git submodule update --init`.

### Modelo de RNNoise v0.2

`app/src/main/cpp/rnnoise2` necesita los archivos del modelo (`src/rnnoise_data*.c/h` y `models/`), que no vienen en el repositorio de Xiph. Descárgalos dentro de esa carpeta con el script oficial:

```bash
cd app/src/main/cpp/rnnoise2
./download_model.sh
```

## Compilar

```powershell
.\compilar.ps1 -ConInternet   # primera vez, descarga dependencias de Gradle
.\compilar.ps1                # compilaciones siguientes, sin conexión
.\firmar.ps1                  # firma el APK con una clave local en firma-local/
```

El APK firmado queda en `entregas/`. La carpeta `firma-local/` guarda tu clave y su contraseña protegida con DPAPI: **no se sube al repositorio**. Guarda una copia segura; sin ella no podrás actualizar la app instalada con la misma firma.

## Componentes nativos

| Carpeta en `app/src/main/cpp` | Proyecto | Licencia |
|---|---|---|
| `oboe` | Google Oboe 1.11.2 | Apache-2.0 |
| `rnnoise` | Xiph RNNoise v0.1.1 | BSD-3-Clause |
| `rnnoise2` | Xiph RNNoise v0.2 | BSD-3-Clause |
| `ebur128` | libebur128 v1.2.6 | MIT |
| `stretch`, `signalsmith-linear` | Signalsmith Stretch / Linear | MIT |
| `lame-3.100` | LAME 3.100 (incluido) | LGPL |


## Verificación

- `bash gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest` ejecuta las pruebas del modelo de sesión y compila los APK de prueba.
- `bash app/src/test/cpp/run.sh` prueba el análisis y procesamiento con señales sintéticas y el click previo en 3/4, 4/4 y 6/8. Usa Linux, un compilador C/C++17, los submódulos y `JAVA_HOME` apuntando al JDK.

### APKSim y GitHub Actions

Con el APK de depuración compilado y Docker con contenedores Linux, ejecuta `bash pruebas/apksim/run.sh` desde la raíz. La prueba usa la imagen oficial de [APKSim](https://apksim.dev/) 0.101.0 fijada por digest. El contenedor funciona sin red, con el APK y el guion montados en modo de lectura. El puerto de control queda dentro del contenedor.

En cada perfil se abre una sesión nueva, se cambia el compás y el tempo, se comprueba la vinculación del volumen y se añaden Voz 5 y Piano. También se prueban los acordes, deshacer y rehacer, el panel de exportación y la importación de un proyecto con voz y base sintéticas. Se comprueban los controles y sus valores. Las capturas son para revisión visual. El directorio `app/build/apksim-*/` contiene los pasos, capturas, registros y un informe JUnit.

El flujo `Estudio Vocal en Android` corre en los PR, en los cambios a main y bajo petición. Guarda los resultados durante siete días. La simulación cubre la interfaz sin llamar a Oboe. La captura y la calibración requieren un dispositivo físico.

### Audio en un teléfono desde Windows

1. Compila ambos APK con la misma clave de depuración. Ejecuta `python pruebas/paquete-windows.py` para crear `entregas/EstudioVocal-Windows.zip`.
2. Extrae el ZIP en Windows, abre `Probar.cmd` y sigue las [indicaciones de conexión](pruebas/windows/LEEME.txt). Usa Android 11 o posterior con depuración inalámbrica y una red privada de confianza. El emparejamiento se hace localmente. No publiques ADB ni compartas el código.
3. El script usa ADB instalado o descarga la versión de Google 37.0.3 con comprobación SHA-256 si aceptas la descarga. Instala la variante `.prueba` y su instrumentación. Si Android rechaza otra firma, conserva los datos y usa la misma clave de depuración que en la instalación anterior.
4. La prueba `hardware` graba dos segundos tras cuatro pulsos a 120 BPM, comprueba la duración, procesa la voz, deshace la edición y mide el desfase acústico sin guardar una nueva calibración. La prueba `motor` usa señales sintéticas y verifica efectos, mezcla, exportación y recuperación de proyectos en el teléfono. El informe local `resultado-*.txt` debe indicar `HARDWARE_OK` y `PRUEBAS_OK`. Una ejecución interrumpida puede dejar una sesión temporal en la app de prueba.
