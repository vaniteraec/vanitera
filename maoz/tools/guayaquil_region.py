W, E, S, N = -80.20, -79.70, -2.40, -1.85


def contains(lat, lon):
    return S <= lat <= N and W <= lon <= E
