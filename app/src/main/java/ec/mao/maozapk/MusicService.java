package ec.mao.maozapk;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Reproductor propio y liviano: un MediaPlayer, una sesión de medios y una notificación. */
public class MusicService extends Service implements AudioManager.OnAudioFocusChangeListener {
    private static final int NOTIF = 7;
    private static final String CH = "maozapk_musica";

    static volatile MusicService instance;
    static volatile MediaSession.Token token;
    static volatile Runnable onState;
    static List<Library.Song> queue = new ArrayList<>();
    static int index;
    static boolean shuffle;
    static boolean repeat = true;

    private MediaPlayer mp;
    private MediaSession session;
    private AudioManager am;
    private AudioFocusRequest focus;
    private boolean prepared, resumeOnFocus;
    static volatile boolean loading;
    private Bitmap art;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Random rnd = new Random();

    static void play(Context c, List<Library.Song> q, int i) {
        queue = new ArrayList<>(q);
        index = i;
        Intent it = new Intent(c, MusicService.class).setAction("play");
        c.startForegroundService(it);
    }

    static boolean active() {
        MusicService s = instance;
        return s != null && (s.mp != null || loading);
    }

    static Library.Song current() {
        return index >= 0 && index < queue.size() ? queue.get(index) : null;
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        am = getSystemService(AudioManager.class);
        session = new MediaSession(this, "MAOZAPK");
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { resume(); }
            @Override public void onPause() { pause(); }
            @Override public void onSkipToNext() { next(true); }
            @Override public void onSkipToPrevious() { previous(); }
            @Override public void onSeekTo(long pos) { if (prepared) { mp.seekTo((int) pos); state(); } }
            @Override public void onStop() { stopSelf(); }
        });
        session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
        session.setActive(true);
        token = session.getSessionToken();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startFg();
        String a = intent == null ? null : intent.getAction();
        if ("play".equals(a)) playIndex(index);
        else if ("toggle".equals(a)) { if (mp != null && mp.isPlaying()) pause(); else resume(); }
        else if ("next".equals(a)) next(true);
        else if ("prev".equals(a)) previous();
        return START_NOT_STICKY;
    }

    private void playIndex(int i) {
        if (queue.isEmpty()) return;
        index = Math.max(0, Math.min(i, queue.size() - 1));
        Library.Song s = queue.get(index);
        release();
        prepared = false;
        art = null;
        loading = false;
        if (s.phone) {
            // Canción del teléfono por cable: primero se copia a la caché.
            loading = true;
            meta(s);
            state();
            new Thread(() -> {
                java.io.File f = PhoneUsb.fetch(this, s);
                ui.post(() -> {
                    if (current() != s) return;
                    loading = false;
                    if (f == null) { ui.postDelayed(() -> next(false), 400); return; }
                    start(s, android.net.Uri.fromFile(f));
                    prefetchNext();
                });
            }, "telefono").start();
            return;
        }
        start(s, s.uri());
    }

    private void prefetchNext() {
        if (queue.size() < 2 || shuffle) return;
        Library.Song n = queue.get((index + 1) % queue.size());
        if (n.phone) new Thread(() -> PhoneUsb.fetch(this, n), "telefono-sig").start();
    }

    private void start(Library.Song s, android.net.Uri uri) {
        release();
        prepared = false;
        mp = new MediaPlayer();
        mp.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
        mp.setOnPreparedListener(p -> {
            prepared = true;
            if (requestFocus()) p.start();
            meta(s);
            state();
        });
        mp.setOnCompletionListener(p -> next(false));
        mp.setOnErrorListener((p, w, e) -> { ui.postDelayed(() -> next(false), 500); return true; });
        try {
            mp.setDataSource(this, uri);
            mp.prepareAsync();
        } catch (Exception e) {
            ui.postDelayed(() -> next(false), 300);
        }
        meta(s);
        state();
        String artPath = uri.getPath();
        new Thread(() -> {
            Bitmap b = loadArt(artPath);
            ui.post(() -> { if (current() == s) { art = b; meta(s); startFg(); } });
        }, "caratula").start();
    }

    private void resume() {
        if (mp == null) { if (!queue.isEmpty()) playIndex(index); return; }
        if (prepared && requestFocus()) mp.start();
        state();
    }

    private void pause() {
        if (mp != null && prepared && mp.isPlaying()) mp.pause();
        state();
    }

    private void next(boolean user) {
        if (queue.isEmpty()) return;
        int n;
        if (shuffle && queue.size() > 1) {
            do n = rnd.nextInt(queue.size()); while (n == index);
        } else {
            n = index + 1;
            if (n >= queue.size()) {
                if (!repeat && !user) { pause(); return; }
                n = 0;
            }
        }
        playIndex(n);
    }

    private void previous() {
        if (mp != null && prepared && mp.getCurrentPosition() > 4000) { mp.seekTo(0); state(); return; }
        playIndex(index - 1 < 0 ? queue.size() - 1 : index - 1);
    }

    private boolean requestFocus() {
        if (focus == null) {
            focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setOnAudioFocusChangeListener(this).build();
        }
        return am.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }

    @Override
    public void onAudioFocusChange(int f) {
        if (mp == null || !prepared) return;
        if (f == AudioManager.AUDIOFOCUS_LOSS) { pause(); }
        else if (f == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT || f == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
            if (mp.isPlaying()) { resumeOnFocus = true; mp.pause(); state(); }
        } else if (f == AudioManager.AUDIOFOCUS_GAIN && resumeOnFocus) {
            resumeOnFocus = false;
            mp.start();
            state();
        }
    }

    private void meta(Library.Song s) {
        MediaMetadata.Builder b = new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, s.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, loading ? "Cargando desde el teléfono…"
                        : s.artist.isEmpty() ? (s.phone ? PhoneUsb.name : s.usb ? "Memoria USB" : "Memoria interna") + " · " + s.folder : s.artist)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, prepared ? mp.getDuration() : s.duration);
        if (art != null) b.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art);
        session.setMetadata(b.build());
    }

    private void state() {
        boolean playing = mp != null && prepared && mp.isPlaying();
        long pos = mp != null && prepared ? mp.getCurrentPosition() : 0;
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
                        | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_SEEK_TO)
                .setState(playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, pos, playing ? 1f : 0f)
                .build());
        startFg();
        Runnable r = onState;
        if (r != null) ui.post(r);
    }

    private void startFg() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm.getNotificationChannel(CH) == null) {
            NotificationChannel ch = new NotificationChannel(CH, "Música MAOZAPK", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        Library.Song s = current();
        boolean playing = mp != null && prepared && mp.isPlaying();
        Notification n = new Notification.Builder(this, CH)
                .setSmallIcon(R.drawable.ic_music)
                .setContentTitle(s == null ? "MAOZAPK" : s.title)
                .setContentText(s == null ? "" : s.artist)
                .setLargeIcon(art)
                .setOngoing(playing)
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE))
                .addAction(new Notification.Action.Builder(null, "Anterior", pi("prev", 1)).build())
                .addAction(new Notification.Action.Builder(null, playing ? "Pausa" : "Reproducir", pi("toggle", 2)).build())
                .addAction(new Notification.Action.Builder(null, "Siguiente", pi("next", 3)).build())
                .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken()).setShowActionsInCompactView(0, 1, 2))
                .build();
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            else startForeground(NOTIF, n);
        } catch (Exception ignored) {
        }
    }

    private PendingIntent pi(String action, int code) {
        return PendingIntent.getService(this, code, new Intent(this, MusicService.class).setAction(action), PendingIntent.FLAG_IMMUTABLE);
    }

    private static Bitmap loadArt(String path) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(path);
            byte[] b = r.getEmbeddedPicture();
            if (b == null) return null;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(b, 0, b.length, o);
            int s = 1;
            while (o.outWidth / (s * 2) >= 400) s *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = s;
            return BitmapFactory.decodeByteArray(b, 0, b.length, o);
        } catch (Exception e) {
            return null;
        } finally {
            try { r.release(); } catch (Exception ignored) {}
        }
    }

    private void release() {
        if (mp != null) {
            try { mp.release(); } catch (Exception ignored) {}
            mp = null;
        }
    }

    long position() { return mp != null && prepared ? mp.getCurrentPosition() : 0; }

    @Override
    public void onDestroy() {
        release();
        if (focus != null) am.abandonAudioFocusRequest(focus);
        session.setActive(false);
        session.release();
        token = null;
        instance = null;
        Runnable r = onState;
        if (r != null) ui.post(r);
        super.onDestroy();
    }
}
