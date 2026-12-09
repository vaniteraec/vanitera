#!/usr/bin/env python3
"""Arma assets/maoz/voz.pak: la voz de la guía de MAOZ (frases sueltas que se juntan al hablar, como los paquetes de
voz de Waze). Así la radio habla sin internet y aunque no tenga ningún motor de voz instalado.

Uso:  pip install piper-tts
      python3 voz_clips.py <carpeta de la voz> ../src/main/assets/maoz/voz.pak
La voz: Piper «es_MX-claude-high» (licencia Apache 2.0), p. ej. de
https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-es_MX-claude-high.tar.bz2

Formato de voz.pak (todo big-endian): «MVZ1», int frecuencia, int cantidad, y por frase: UTF (clave), int muestras,
int posición, int largo; luego los datos. Cada frase va en IMA ADPCM de 4 bits (se decodifica en Java, sin depender
de los códecs de la radio), empezando con predictor 0 e índice 0.
"""
import os, struct, sys
import numpy as np

# clave → texto. Las distancias terminan en coma: luego viene la maniobra («En 300 metros,» + «gira a la derecha.»)
FRASES = {
    "d50": "En cincuenta metros,", "d100": "En cien metros,", "d150": "En ciento cincuenta metros,",
    "d200": "En doscientos metros,", "d250": "En doscientos cincuenta metros,", "d300": "En trescientos metros,",
    "d400": "En cuatrocientos metros,", "d500": "En quinientos metros,", "d600": "En seiscientos metros,",
    "d700": "En setecientos metros,", "d800": "En ochocientos metros,", "d1000": "En un kilómetro,",
    "d1500": "En un kilómetro y medio,", "d2000": "En dos kilómetros,",
    "recto": "continúa recto.", "der": "gira a la derecha.", "izq": "gira a la izquierda.",
    "der_s": "mantente a la derecha.", "izq_s": "mantente a la izquierda.",
    "der_f": "gira fuerte a la derecha.", "izq_f": "gira fuerte a la izquierda.",
    "retorno": "haz el retorno.", "red": "entra al redondel.",
    "red1": "toma la primera salida del redondel.", "red2": "toma la segunda salida del redondel.",
    "red3": "toma la tercera salida del redondel.", "red4": "toma la cuarta salida del redondel.",
    "red5": "toma la quinta salida del redondel.",
    "salida": "toma la salida.", "incorp": "incorpórate a la vía.",
    "llegaras": "llegarás a tu destino.", "llegaste": "Has llegado a tu destino.",
    "dest_der": "Tu destino está a la derecha.", "dest_izq": "Tu destino está a la izquierda.",
    "luego": "Luego,",
    "inicio": "Iniciando la ruta. ¡Vamos!", "recalc": "Recalculando la ruta.", "radar": "Radar de velocidad adelante.",
    "elev_sube": "sube al paso elevado.", "elev_no_der": "no subas al paso elevado: sigue por la derecha.",
    "elev_no_izq": "no subas al paso elevado: sigue por la izquierda.",
    "prueba": "Hola, Mao. Así te voy a guiar: en trescientos metros, gira a la derecha.",
}
SR = 22050
STEP = [7, 8, 9, 10, 11, 12, 13, 14, 16, 17, 19, 21, 23, 25, 28, 31, 34, 37, 41, 45, 50, 55, 60, 66, 73, 80, 88, 97, 107,
        118, 130, 143, 157, 173, 190, 209, 230, 253, 279, 307, 337, 371, 408, 449, 494, 544, 598, 658, 724, 796, 876, 963,
        1060, 1166, 1282, 1411, 1552, 1707, 1878, 2066, 2272, 2499, 2749, 3024, 3327, 3660, 4026, 4428, 4871, 5358, 5894,
        6484, 7132, 7845, 8630, 9493, 10442, 11487, 12635, 13899, 15289, 16818, 18500, 20350, 22385, 24623, 27086, 29794,
        32767]
IDX = [-1, -1, -1, -1, 2, 4, 6, 8, -1, -1, -1, -1, 2, 4, 6, 8]

def adpcm(pcm):
    """IMA ADPCM (dos muestras por byte, la primera en los 4 bits bajos)."""
    pred, idx, out, nib = 0, 0, bytearray(), []
    for s in pcm:
        st = STEP[idx]; d = int(s) - pred; code = 0
        if d < 0: code = 8; d = -d
        diff = st >> 3
        if d >= st: code |= 4; d -= st; diff += st
        st >>= 1
        if d >= st: code |= 2; d -= st; diff += st
        st >>= 1
        if d >= st: code |= 1; diff += st
        pred = pred - diff if code & 8 else pred + diff
        pred = max(-32768, min(32767, pred))
        idx = max(0, min(88, idx + IDX[code]))
        nib.append(code)
    if len(nib) % 2: nib.append(0)
    for i in range(0, len(nib), 2): out.append(nib[i] | (nib[i + 1] << 4))
    return bytes(out)

def recortar(x, sr):
    """Quita el silencio del principio y del final (deja 40 ms) y empareja el volumen de todas las frases."""
    env = np.convolve(np.abs(x), np.ones(int(sr * 0.01)) / int(sr * 0.01), "same")
    on = np.where(env > 0.02)[0]
    if len(on): x = x[max(0, on[0] - int(sr * 0.04)): min(len(x), on[-1] + int(sr * 0.06))]
    rms = np.sqrt(np.mean(x[np.abs(x) > 0.01] ** 2)) if np.any(np.abs(x) > 0.01) else 0.1
    x = x * (0.20 / rms)                                   # todas al mismo volumen (alto: se oye sobre el motor)
    x = np.tanh(x * 1.2) / np.tanh(1.2)                    # limitador suave: sin recortes
    return x

def main(voz, dst):
    from piper import PiperVoice, SynthesisConfig
    name = os.path.basename(voz.rstrip("/")).replace("vits-piper-", "")
    v = PiperVoice.load(os.path.join(voz, name + ".onnx"), config_path=os.path.join(voz, name + ".onnx.json"))
    cfg = SynthesisConfig(length_scale=0.92, noise_scale=0.6, noise_w_scale=0.7)
    clips = {}
    for k, t in FRASES.items():
        ch = list(v.synthesize(t[0].upper() + t[1:], syn_config=cfg))
        x = np.concatenate([c.audio_float_array for c in ch]).astype(np.float64)
        sr = ch[0].sample_rate
        if sr != SR: raise SystemExit("la voz debe ser de %d Hz" % SR)
        x = recortar(x, sr)
        clips[k] = (np.clip(x, -1, 1) * 32000).astype(np.int16)
    head = b"MVZ1" + struct.pack(">ii", SR, len(clips))
    ents, data = [], b""
    for k, pcm in clips.items():
        a = adpcm(pcm)
        ents.append((k, len(pcm), len(data), len(a))); data += a
    idx = b"".join(struct.pack(">H", len(k.encode())) + k.encode() + struct.pack(">iii", n, o, l) for k, n, o, l in ents)
    with open(dst, "wb") as f: f.write(head + idx + data)
    tot = sum(len(p) for p in clips.values()) / SR
    print("frases:", len(clips), "· %.0f s de voz ·" % tot, os.path.getsize(dst) // 1024, "KB")

if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
