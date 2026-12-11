package ec.mao.maozapk;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Buscador de vidrio sobre el mapa: sugerencias al escribir, categorías cercanas y botón Ir. */
public class SearchPanel extends LinearLayout {
    interface Host {
        double[] here();
        void go(Places.Place p);
        void goText(String text);
        void showOnMap(List<Places.Place> list, int selected);
        void voice();
        void resolveText(String text);
        void close();
        List<String> recents();
        String place(String key);
    }

    private final Host host;
    private final EditText edit;
    private final TextView status;
    private final LinearLayout list;
    private final ScrollView scroll;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private List<Places.Place> results = new ArrayList<>();
    private int selected = -1;
    private int requestId;
    private final Runnable debounced = this::runSearch;
    private boolean quiet;

    SearchPanel(Context c, Host h) {
        super(c);
        host = h;
        setOrientation(VERTICAL);
        setBackground(U.glassStrong(26));
        setPadding(U.px(16), U.px(16), U.px(16), U.px(12));
        setClickable(true);

        // Barra de búsqueda.
        LinearLayout bar = U.row(c);
        bar.setBackground(U.roundStroke(Color.WHITE, 18, 0xFFD5E2F5));
        bar.setPadding(U.px(14), 0, U.px(6), 0);
        bar.addView(U.icon(c, R.drawable.ic_search, 26, U.ACCENT));
        edit = new EditText(c);
        edit.setBackground(null);
        edit.setHint("Buscar lugar, dirección o negocio");
        edit.setHintTextColor(0xFF98A4B3);
        edit.setTextColor(U.INK);
        edit.setSingleLine(true);
        edit.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN);
        edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        edit.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.px(21));
        edit.setPadding(U.px(10), U.px(14), U.px(6), U.px(14));
        bar.addView(edit, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        ImageView clear = U.icon(c, R.drawable.ic_close, 40, U.INK2);
        int cp = U.px(9);
        clear.setPadding(cp, cp, cp, cp);
        clear.setOnClickListener(v -> { edit.setText(""); showHome(); });
        bar.addView(clear);
        ImageView mic = U.icon(c, R.drawable.ic_mic, 40, U.ACCENT);
        mic.setPadding(cp, cp, cp, cp);
        mic.setOnClickListener(v -> host.voice());
        bar.addView(mic);
        LinearLayout top = U.row(c);
        top.addView(bar, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        ImageView close = U.roundButton(c, R.drawable.ic_close, 46, U.INK);
        close.setOnClickListener(v -> host.close());
        top.addView(close, U.margins(U.lp(U.px(46), U.px(46)), 10, 0, 0, 0));
        addView(top);

        // Categorías.
        HorizontalScrollView hs = new HorizontalScrollView(c);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = U.row(c);
        TextView paste = U.text(c, "📋 Pegar ubicación", 16, Color.WHITE, true);
        paste.setBackground(U.round(U.ACCENT, 16));
        paste.setPadding(U.px(14), U.px(9), U.px(14), U.px(9));
        paste.setOnClickListener(v -> {
            android.content.ClipboardManager cm = getContext().getSystemService(android.content.ClipboardManager.class);
            CharSequence t = null;
            if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0)
                t = cm.getPrimaryClip().getItemAt(0).coerceToText(getContext());
            if (t == null || t.toString().trim().isEmpty()) {
                setStatus("COPIA PRIMERO UN ENLACE O UNA UBICACIÓN (WHATSAPP, GOOGLE MAPS)");
                return;
            }
            hideKeyboard();
            setStatus("LEYENDO LA UBICACIÓN…");
            host.resolveText(t.toString());
        });
        chips.addView(paste, U.margins(U.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT), 0, 0, 8, 0));
        for (String[] cat : Places.CATS) {
            TextView chip = U.text(c, cat[0], 16, U.INK, true);
            chip.setBackground(U.glass(16));
            chip.setPadding(U.px(14), U.px(9), U.px(14), U.px(9));
            chip.setOnClickListener(v -> nearby(cat));
            chips.addView(chip, U.margins(U.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT), 0, 0, 8, 0));
        }
        hs.addView(chips);
        addView(hs, U.margins(U.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 0, 12, 0, 0));

        status = U.text(c, "", 14, U.INK2, true);
        status.setLetterSpacing(0.05f);
        addView(status, U.margins(U.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 4, 14, 0, 6));

        scroll = new ScrollView(c);
        scroll.setVerticalScrollBarEnabled(false);
        list = U.col(c);
        scroll.addView(list);
        addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        edit.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int d) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int d) {}
            @Override public void afterTextChanged(Editable s) {
                if (quiet) return;
                ui.removeCallbacks(debounced);
                if (s.toString().trim().length() >= 2) ui.postDelayed(debounced, 450);
                else if (s.length() == 0) showHome();
            }
        });
        edit.setOnEditorActionListener((v, a, e) -> { ui.removeCallbacks(debounced); runSearch(); hideKeyboard(); return true; });
    }

    void open(String query) { open(query, true); }

    void open(String query, boolean keyboard) {
        setVisibility(VISIBLE);
        if (!keyboard) { ui.removeCallbacks(debounced); return; }
        if (query != null && !query.isEmpty()) {
            edit.setText(query);
            edit.setSelection(query.length());
            ui.removeCallbacks(debounced);
            runSearch();
        } else {
            showHome();
            edit.requestFocus();
            ui.postDelayed(() -> {
                InputMethodManager im = getContext().getSystemService(InputMethodManager.class);
                if (im != null) im.showSoftInput(edit, InputMethodManager.SHOW_IMPLICIT);
            }, 250);
        }
    }

    void hideKeyboard() {
        InputMethodManager im = getContext().getSystemService(InputMethodManager.class);
        if (im != null) im.hideSoftInputFromWindow(edit.getWindowToken(), 0);
    }

    void selectFromMap(int i) {
        if (i < 0 || i >= results.size()) return;
        selected = i;
        render();
        View row = list.getChildAt(i);
        if (row != null) scroll.smoothScrollTo(0, row.getTop());
    }

    /** Sin texto: casa, trabajo y recientes. */
    private void showHome() {
        requestId++;
        results = new ArrayList<>();
        selected = -1;
        host.showOnMap(results, -1);
        list.removeAllViews();
        status.setText("ACCESOS RÁPIDOS");
        String home = host.place("home"), work = host.place("work");
        if (home != null) quickRow("Casa", home, R.drawable.ic_home);
        if (work != null) quickRow("Trabajo", work, R.drawable.ic_place);
        for (String r : host.recents()) quickRow(r, "Búsqueda reciente", R.drawable.ic_time);
        if (list.getChildCount() == 0) {
            TextView t = U.text(getContext(), "Escribe un lugar o toca una categoría para ver lo que hay cerca.", 16, U.INK2, false);
            t.setSingleLine(false);
            list.addView(t);
        }
    }

    private void quickRow(String title, String sub, int icon) {
        LinearLayout r = row(title, sub, "", icon, U.ACCENT, false);
        r.setOnClickListener(v -> {
            if ("Búsqueda reciente".equals(sub)) { edit.setText(title); edit.setSelection(title.length()); runSearch(); }
            else host.goText(sub);
        });
        list.addView(r);
    }

    /** Muestra lugares ya resueltos (por ejemplo, una ubicación compartida). */
    void showPlaces(List<Places.Place> list, String title) {
        setVisibility(VISIBLE);
        quiet = true;
        edit.setText("");
        quiet = false;
        hideKeyboard();
        requestId++;
        show(list, null, title);
    }

    void setStatus(String t) { status.setText(t); }

    private void runSearch() {
        String q = edit.getText().toString().trim();
        if (q.length() < 2) return;
        if (q.contains("http") || q.startsWith("geo:") || q.matches(".*-?\\d{1,2}\\.\\d{3,}\\s*,\\s*-?\\d{1,3}\\.\\d{3,}.*")) {
            status.setText("LEYENDO LA UBICACIÓN…");
            host.resolveText(q);
            return;
        }
        final int id = ++requestId;
        status.setText("BUSCANDO…");
        double[] h = host.here();
        bg.execute(() -> {
            List<Places.Place> r;
            String err = null;
            try { r = Places.search(q, h[0], h[1]); } catch (Exception e) { r = new ArrayList<>(); err = "Sin conexión. Conecta la radio al hotspot del teléfono."; }
            List<Places.Place> fr = r;
            String fe = err;
            ui.post(() -> { if (id == requestId) show(fr, fe, "SUGERENCIAS"); });
        });
    }

    private void nearby(String[] cat) {
        String label = cat[0];
        hideKeyboard();
        final int id = ++requestId;
        status.setText(label.toUpperCase() + " CERCA · BUSCANDO…");
        double[] h = host.here();
        bg.execute(() -> {
            List<Places.Place> r;
            String err = null;
            try { r = Places.nearby(cat, h[0], h[1]); } catch (Exception e) { r = new ArrayList<>(); err = "No se pudo buscar ahora. Revisa la conexión e intenta otra vez."; }
            List<Places.Place> fr = r;
            String fe = err;
            ui.post(() -> { if (id == requestId) show(fr, fe, label.toUpperCase() + " CERCA DE TI"); });
        });
    }

    private void show(List<Places.Place> r, String err, String title) {
        results = r;
        selected = r.isEmpty() ? -1 : 0;
        status.setText(err != null ? err : r.isEmpty() ? "SIN RESULTADOS" : title + " · " + r.size());
        render();
    }

    private void render() {
        list.removeAllViews();
        for (int i = 0; i < results.size(); i++) {
            Places.Place p = results.get(i);
            String sub = p.cat + (p.detail == null || p.detail.isEmpty() ? "" : " · " + p.detail);
            LinearLayout r = row(p.name, sub, Places.fmtDist(p.dist), R.drawable.ic_place, i == selected ? U.ACCENT : 0xFF8FA3BF, true);
            if (i == selected) r.setBackground(U.roundStroke(0xE6FFFFFF, 18, 0xFF9FBDF2));
            final int idx = i;
            r.setOnClickListener(v -> { selected = idx; render(); });
            r.getChildAt(r.getChildCount() - 1).setOnClickListener(v -> host.go(p));
            list.addView(r);
        }
        host.showOnMap(results, selected);
    }

    private LinearLayout row(String title, String sub, String dist, int icon, int iconColor, boolean goButton) {
        Context c = getContext();
        LinearLayout r = U.row(c);
        r.setPadding(U.px(10), U.px(10), U.px(10), U.px(10));
        ImageView ic = U.icon(c, icon, 40, Color.WHITE);
        int p = U.px(9);
        ic.setPadding(p, p, p, p);
        ic.setBackground(U.round(iconColor, 20));
        r.addView(ic);
        LinearLayout t = U.col(c);
        t.setPadding(U.px(12), 0, U.px(8), 0);
        t.addView(U.text(c, title, 18, U.INK, true));
        TextView s = U.text(c, sub, 14, U.INK2, false);
        s.setPadding(0, U.px(3), 0, 0);
        t.addView(s);
        r.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (!dist.isEmpty()) r.addView(U.text(c, dist, 14, U.INK2, true));
        if (goButton) {
            LinearLayout go = U.row(c);
            go.setGravity(Gravity.CENTER);
            go.setBackground(U.round(U.ACCENT, 16));
            go.setPadding(U.px(12), U.px(8), U.px(14), U.px(8));
            go.addView(U.icon(c, R.drawable.ic_directions, 22, Color.WHITE));
            TextView gt = U.text(c, "Ir", 16, Color.WHITE, true);
            gt.setPadding(U.px(6), 0, 0, 0);
            go.addView(gt);
            r.addView(go, U.margins(U.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT), 10, 0, 0, 0));
        }
        return r;
    }

    @SuppressWarnings("unused")
    private static ColorStateList tint(int c) { return ColorStateList.valueOf(c); }
}
