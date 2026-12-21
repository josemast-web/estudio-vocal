"""Ejecuta recorridos de interfaz con el APK real, sin abrir el motor Oboe."""
import io
import json
import math
import struct
import wave
import zipfile
from pathlib import Path
import re
import socket
import subprocess
import time
import traceback
import xml.etree.ElementTree as ET

RESULTS = Path("/work/results")
RESULTS.mkdir(exist_ok=True)


def connect(process):
    end = time.monotonic() + 60
    while process.poll() is None and time.monotonic() < end:
        try:
            return socket.create_connection(("127.0.0.1", 7400), timeout=15)
        except ConnectionRefusedError:
            time.sleep(.1)
    raise RuntimeError("APKSim no abrió el canal de control")


class Studio:
    def __init__(self, stream, folder):
        self.stream = stream
        self.folder = folder
        self.steps = []

    def command(self, cmd):
        self.stream.write(cmd + "\n")
        self.stream.flush()
        reply = self.stream.readline().strip()
        self.steps.append((cmd, reply))
        if (not reply and cmd != "nodes") or reply.startswith(("error:", "unknown command:", "not found:")):
            raise RuntimeError(f"{cmd} → {reply}")
        return reply

    def labels(self):
        return set(re.findall(r'(?:text|desc)="([^"]+)"', self.command("nodes")))

    def expect(self, *labels, absent=()):
        end = time.monotonic() + 6
        while True:
            actual = self.labels()
            missing, extra = set(labels) - actual, set(absent) & actual
            if not missing and not extra:
                return
            if time.monotonic() > end:
                raise AssertionError(f"Faltan {missing}, sobran {extra}. Etiquetas {sorted(actual)}")
            time.sleep(.2)

    def tap(self, label):
        self.expect(label)
        response = self.command("tap-text " + label)
        if not response.startswith("tapped "):
            raise AssertionError(response)
        self.command("settle 3000")

    def shot(self, name):
        path = self.folder / (name + ".png")
        self.command("shot " + str(path))
        if path.read_bytes()[:8] != b"\x89PNG\r\n\x1a\n":
            raise AssertionError(f"Captura inválida {path}")


def project():
    # Import a real, versioned project to exercise the timeline without a microphone.
    song = dict(version=3, name="Ensayo", bpm=120, meter=4, click=True, root=0, minor=False,
                notes=[], volumes=[1000]*6, muted=[False]*6, clips=[])
    with zipfile.ZipFile("/work/ensayo.zip", "w") as archive:
        for track, channels in [(0, 1), (7, 2)]:
            name = f"12345678-1234-4321-8123-12345678901{track}.wav"
            data = io.BytesIO()
            with wave.open(data, "wb") as audio:
                audio.setparams((channels, 2, 48000, 0, "NONE", ""))
                audio.writeframes(b"".join(struct.pack("<h", round(7000*math.sin(i*.04))) * channels
                                           for i in range(48000)))
            archive.writestr(name, data.getvalue())
            if track == 0:
                song["clips"].append(["take", name, 0, 0, 0, 48000, 1000, 0, 0, "Toma"])
            else:
                song["base"] = dict(file=name, frames=48000, label="Base sintética")
        archive.writestr("sesion.json", json.dumps(song))


def exercise(ui):
    ui.command("wait until text=Omitir visible=true timeout=10000")
    ui.tap("Omitir")
    add = "＋ Añadir pista"
    ui.expect("Voz 1", "Voz 2", "Voz 3", "Voz 4", "Click", add, "Grabar",
              "4/4 · 96 BPM", absent=("Voz 5", "Base", "Piano"))
    ui.shot("01-inicio")
    ui.tap("Ajustes musicales")
    ui.expect("3/4", "4/4", "6/8", "Libre", "Toca aquí al ritmo", "Cuenta previa de un compás")
    ui.tap("6/8")
    ui.tap("Subir un BPM")
    ui.expect("97", "BPM · negra con puntillo")
    ui.shot("02-compas")
    ui.tap("Guardar ajustes")
    ui.expect("6/8 · 97 BPM")
    ui.tap("Preparar grabación")
    ui.expect("Guía de grabación · 100 %", "Cuenta previa de un compás")
    ui.shot("03-grabacion")
    ui.tap("Cerrar")
    ui.tap("Voz 2")
    ui.tap("Volumen")
    ui.expect("Voz 2 · 80 %", "20 % menos que Voz 1")
    ui.shot("04-volumen")
    ui.tap("Ajustes musicales")
    link = "Vincular voces 2 a 5 a Voz 1"
    if link not in ui.labels():
        # In landscape the mixer sits below the fold. Scroll from the key heading.
        ui.expect("Tonalidad")
        anchor = re.search(r'\[(\d+),(\d+),\d+,\d+\] text="Tonalidad"', ui.command("nodes"))
        x, y = map(int, anchor.groups())
        ui.command(f"drag {x+20} {y+10} {x+20} {y//2} 400")
        ui.command("settle 3000")
    ui.tap(link)
    ui.expect("Guardar ajustes", absent=("20 % menos que Voz 1",))
    ui.tap("Guardar ajustes")
    ui.tap("Volumen")
    ui.expect("Voz 2 · 100 %", absent=("20 % menos que Voz 1",))
    ui.tap("Cerrar")
    ui.tap(add)
    ui.expect("Base", "Piano", "Voz 5")
    ui.tap("Voz 5")
    ui.expect("Voz 5, línea de tiempo")
    ui.tap(add)
    ui.expect("Base", "Piano", absent=("Voz 5",))
    ui.tap("Piano")
    ui.expect("Piano, línea de tiempo", "Acordes")
    ui.tap("Dm")
    ui.expect("Dm, 1 pulso")
    ui.shot("05-piano")
    ui.tap("Deshacer")
    ui.expect("Acordes", absent=("Dm, 1 pulso",))
    ui.tap("Rehacer")
    ui.expect("Dm, 1 pulso")
    ui.tap("Exportar")
    ui.expect("MP3", "WAV", "Proyecto")
    ui.tap("WAV")
    ui.expect("Guardar WAV…")
    ui.shot("06-exportar")
    ui.tap("Cerrar")
    ui.tap("Sesiones")
    ui.tap("Importar proyecto")
    if not ui.command("pick /work/ensayo.zip").startswith("picked "):
        raise AssertionError("No se pudo seleccionar el ZIP")
    ui.expect("Ensayo", "Mejorar Voz 1", "Base, línea de tiempo", "4/4 · 120 BPM")
    ui.command("settle 3000")
    ui.shot("07-proyecto")
    ui.tap("Base")
    ui.expect("Base sintética", "Cambiar base")
    ui.tap("Quitar")
    ui.expect("Mejorar Voz 1", absent=("Base, línea de tiempo",))
    ui.tap("Deshacer")
    ui.expect("Base, línea de tiempo")


def run(device, theme):
    folder = RESULTS / f"{device}-{theme}"
    folder.mkdir()
    with (folder / "simulator.log").open("w") as log:
        proc = subprocess.Popen(["apksim", "--headless", "--fresh", "--locale", "es-ES",
                                 "--device", device, "--appearance", theme,
                                 "--control", "7400", "app.apk"], stdout=log, stderr=subprocess.STDOUT)
        try:
            with connect(proc) as sock, sock.makefile("rw", encoding="utf-8") as stream:
                ui = Studio(stream, folder)
                try:
                    exercise(ui)
                except Exception:
                    if proc.poll() is None:
                        try:
                            ui.shot("fallo")
                        except Exception:
                            pass
                    raise
                finally:
                    (folder / "pasos.json").write_text(json.dumps(ui.steps, ensure_ascii=False, indent=2))
        finally:
            proc.terminate()
            try:
                proc.wait(timeout=8)
            except subprocess.TimeoutExpired:
                proc.kill()
                proc.wait()


project()
suite = ET.Element("testsuite", name="EstudioVocal.APKSim")
for device, theme in [("phone", "light"), ("tablet", "dark")]:
    case = ET.SubElement(suite, "testcase", name=f"{device}-{theme}")
    start = time.monotonic()
    try:
        run(device, theme)
        print(device, theme, "OK")
    except Exception as exc:
        traceback.print_exc()
        ET.SubElement(case, "failure", message=str(exc)).text = traceback.format_exc()
    case.set("time", f"{time.monotonic()-start:.2f}")
errors = len(suite.findall("testcase/failure"))
suite.set("tests", str(len(suite)))
suite.set("failures", str(errors))
ET.ElementTree(suite).write(RESULTS / "junit.xml", encoding="utf-8", xml_declaration=True)
raise SystemExit(1 if errors else 0)
