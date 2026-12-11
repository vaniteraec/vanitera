package ec.mao.maozapk;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Busca canciones en la memoria USB (cable) y en la memoria interna de la radio. */
final class Library {
    private Library() {}

    static final class Song {
        String title, artist, path, folder;
        long duration;
        boolean usb, phone;
        int mtp;
        String ext = "";
        Uri uri() { return Uri.fromFile(new File(path)); }
    }

    private static final String[] EXT = {".mp3", ".m4a", ".aac", ".flac", ".wav", ".ogg", ".opus", ".wma", ".amr"};

    static List<Song> scan(Context c) {
        List<Song> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        // 1) Índice de Android (rápido).
        try (Cursor cur = c.getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST,
                        MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.DATA},
                MediaStore.Audio.Media.DURATION + " > 20000", null, null)) {
            if (cur != null) {
                while (cur.moveToNext()) {
                    String path = cur.getString(3);
                    if (path == null || !new File(path).exists() || !seen.add(path)) continue;
                    Song s = new Song();
                    s.path = path;
                    s.title = clean(cur.getString(0), path);
                    String ar = cur.getString(1);
                    s.artist = ar == null || ar.contains("<unknown>") ? "" : ar;
                    s.duration = cur.getLong(2);
                    fill(s);
                    out.add(s);
                }
            }
        } catch (Exception ignored) {
        }
        // 2) Recorre memorias USB por si Android no las indexó.
        List<File> roots = new ArrayList<>();
        for (String r : new String[]{"/storage", "/mnt/usb_storage", "/mnt/media_rw", "/mnt/usbhost", "/udisk", "/mnt/udisk"}) {
            File d = new File(r);
            File[] subs = d.listFiles();
            if (subs == null) continue;
            for (File f : subs) {
                String n = f.getName();
                if (n.equals("emulated") || n.equals("self") || !f.canRead()) continue;
                roots.add(f);
            }
        }
        File internalMusic = new File("/storage/emulated/0");
        if (internalMusic.canRead()) roots.add(internalMusic);
        for (File r : roots) walk(r, 0, out, seen);

        Collections.sort(out, (a, b) -> {
            if (a.usb != b.usb) return a.usb ? -1 : 1;
            return a.title.compareToIgnoreCase(b.title);
        });
        return out;
    }

    private static void walk(File dir, int depth, List<Song> out, Set<String> seen) {
        if (depth > 7 || out.size() > 6000) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            String n = f.getName();
            if (n.startsWith(".")) continue;
            if (f.isDirectory()) {
                if (depth == 0 && (n.equals("Android") || n.equals("LOST.DIR"))) continue;
                walk(f, depth + 1, out, seen);
            } else {
                String low = n.toLowerCase(Locale.ROOT);
                boolean audio = false;
                for (String e : EXT) if (low.endsWith(e)) { audio = true; break; }
                if (!audio || f.length() < 150_000) continue;
                String path = f.getAbsolutePath();
                if (!seen.add(path)) continue;
                Song s = new Song();
                s.path = path;
                s.title = clean(null, path);
                s.artist = "";
                fill(s);
                out.add(s);
            }
        }
    }

    private static void fill(Song s) {
        File f = new File(s.path);
        File p = f.getParentFile();
        s.folder = p == null ? "" : p.getName();
        s.usb = !s.path.startsWith("/storage/emulated") && !s.path.startsWith("/sdcard") && !s.path.startsWith("/data");
    }

    private static String clean(String title, String path) {
        if (title != null && !title.trim().isEmpty()) return title.trim();
        String n = new File(path).getName();
        int dot = n.lastIndexOf('.');
        return (dot > 0 ? n.substring(0, dot) : n).replace('_', ' ').trim();
    }
}
