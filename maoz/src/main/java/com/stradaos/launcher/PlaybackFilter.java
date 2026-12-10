package com.stradaos.launcher;

final class PlaybackFilter {
    private PlaybackFilter() { }

    /**
     * MAOZ 3.8: Spotify vuelve a salir en «Audio» (carátula, nombre y controles), igual que las demás apps de música.
     * Se dejó de excluir porque la música de Spotify que viene del iPhone por USB llega con esta misma notificación.
     */
    static boolean excludeFromPlayer(String packageName) {
        return false;
    }
}
