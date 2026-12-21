"""Empaqueta la aplicación y la instrumentación de la misma compilación debug."""
from pathlib import Path
from zipfile import ZipFile, ZIP_DEFLATED

base = Path(__file__).resolve().parent
apks = base.parent / "app/build/outputs/apk"
archivos = [apks / "debug/app-debug.apk", apks / "androidTest/debug/app-debug-androidTest.apk"]
destino = base.parent / "entregas/EstudioVocal-Windows.zip"
destino.parent.mkdir(exist_ok=True)
for path in archivos:
    if not path.is_file():
        raise SystemExit(f"Falta {path}. Compila assembleDebug y assembleDebugAndroidTest.")
with ZipFile(destino, "w", ZIP_DEFLATED) as paquete:
    for archivo in archivos:
        paquete.write(archivo, archivo.name)
    for nombre in ("LEEME.txt", "Probar.cmd", "Probar.ps1"):
        paquete.writestr(nombre, (base / "windows" / nombre).read_text().replace("\n", "\r\n"))
print(destino)
