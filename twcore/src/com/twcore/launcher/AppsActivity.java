package com.twcore.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Cajón de apps: cuadrícula simple con búsqueda tipo terminal. */
public class AppsActivity extends Activity {

    private final Handler h = new Handler(Looper.getMainLooper());
    private List<Apps.App> all = new ArrayList<Apps.App>();
    private final List<Apps.App> shown = new ArrayList<Apps.App>();
    private Adapter adapter;
    private EditText query;
    private TextView count;
    private int loadedVersion = -1;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        int pad = Ui.dp(this, 12);
        root.setPadding(pad, pad, pad, pad);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setBackgroundResource(R.drawable.tile_bg);
        head.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 6), 0);
        root.addView(head, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 52)));

        head.addView(Ui.text(this, MainActivity.PS1 + "ls /apps | grep ", 14, Ui.ACC));
        query = new EditText(this);
        query.setTypeface(Ui.MONO);
        query.setTextSize(16);
        query.setTextColor(Ui.FG);
        query.setHintTextColor(Ui.DIM);
        query.setHint("buscar_");
        query.setBackground(null);
        query.setSingleLine(true);
        query.setImeOptions(EditorInfo.IME_ACTION_GO | EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN);
        head.addView(query, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));

        count = Ui.text(this, "", 12, Ui.DIM);
        count.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 8), 0);
        head.addView(count);

        TextView close = Ui.text(this, "[ x ]", 16, Ui.FG);
        close.setGravity(Gravity.CENTER);
        close.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 14), 0);
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        head.addView(close, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT));

        root.addView(Ui.spacer(this, 10));

        GridView grid = new GridView(this);
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(Ui.dp(this, 118));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setVerticalSpacing(Ui.dp(this, 8));
        grid.setHorizontalSpacing(Ui.dp(this, 8));
        grid.setSelector(android.R.color.transparent);
        grid.setOverScrollMode(View.OVER_SCROLL_NEVER);
        grid.setVerticalScrollBarEnabled(true);
        root.addView(grid, Ui.weight(1, false));

        adapter = new Adapter();
        grid.setAdapter(adapter);
        grid.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                if (Apps.launch(AppsActivity.this, shown.get(pos))) finish();
            }
        });
        grid.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override public boolean onItemLongClick(AdapterView<?> p, View v, int pos, long id) {
                options(shown.get(pos));
                return true;
            }
        });

        query.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { filter(); }
        });
        query.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int actionId, KeyEvent e) {
                if (!shown.isEmpty() && Apps.launch(AppsActivity.this, shown.get(0))) finish();
                return true;
            }
        });

        setContentView(root);
    }

    @Override protected void onResume() {
        super.onResume();
        if (loadedVersion != Apps.version) reload();
    }

    private void reload() {
        loadedVersion = Apps.version;
        all = new ArrayList<Apps.App>(Apps.load(this));
        filter();
        // precargar iconos en segundo plano para que el desplazamiento sea fluido
        final List<Apps.App> snapshot = new ArrayList<Apps.App>(all);
        new Thread(new Runnable() {
            @Override public void run() {
                for (Apps.App a : snapshot) Apps.icon(AppsActivity.this, a);
                h.post(new Runnable() {
                    @Override public void run() { adapter.notifyDataSetChanged(); }
                });
            }
        }).start();
    }

    private void filter() {
        String q = Apps.norm(query.getText().toString());
        shown.clear();
        for (Apps.App a : all) if (q.length() == 0 || a.norm.contains(q) || a.pkg.contains(q)) shown.add(a);
        count.setText(shown.size() + "/" + all.size());
        adapter.notifyDataSetChanged();
    }

    private void options(final Apps.App a) {
        String[] items = {"Abrir", "Información de la app", "Desinstalar"};
        new AlertDialog.Builder(this, R.style.TWDialog)
                .setTitle(a.label)
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        try {
                            if (w == 0) {
                                if (Apps.launch(AppsActivity.this, a)) finish();
                            } else if (w == 1) {
                                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        Uri.parse("package:" + a.pkg)));
                            } else {
                                startActivity(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.pkg)));
                            }
                            overridePendingTransition(0, 0);
                        } catch (Exception ignored) {}
                    }
                })
                .show();
    }

    @Override public void finish() {
        super.finish();
        overridePendingTransition(0, 0);
    }

    private final class Adapter extends BaseAdapter {
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int p) { return shown.get(p); }
        @Override public long getItemId(int p) { return p; }

        @Override public View getView(int p, View v, ViewGroup parent) {
            if (v == null) {
                LinearLayout c = new LinearLayout(AppsActivity.this);
                c.setOrientation(LinearLayout.VERTICAL);
                c.setGravity(Gravity.CENTER);
                int pd = Ui.dp(AppsActivity.this, 10);
                c.setPadding(pd, pd, pd, pd);
                c.setBackgroundResource(R.drawable.tile_bg);
                c.setLayoutParams(new GridView.LayoutParams(GridView.LayoutParams.MATCH_PARENT, Ui.dp(AppsActivity.this, 108)));
                ImageView iv = new ImageView(AppsActivity.this);
                iv.setId(android.R.id.icon);
                c.addView(iv, new LinearLayout.LayoutParams(Ui.dp(AppsActivity.this, 50), Ui.dp(AppsActivity.this, 50)));
                TextView t = Ui.oneLine(Ui.text(AppsActivity.this, "", 12.5f, Ui.FG));
                t.setId(android.R.id.text1);
                t.setGravity(Gravity.CENTER);
                t.setPadding(0, Ui.dp(AppsActivity.this, 8), 0, 0);
                c.addView(t, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
                v = c;
            }
            Apps.App a = shown.get(p);
            ((ImageView) v.findViewById(android.R.id.icon)).setImageDrawable(Apps.icon(AppsActivity.this, a));
            ((TextView) v.findViewById(android.R.id.text1)).setText(a.label);
            return v;
        }
    }
}
