package fr.cyberpunk.worldradio;

import android.Manifest;
import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ListView;
import android.widget.Spinner;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    private ListView list;
    private StationAdapter adapter;
    private EditText search;
    private TextView status;
    private Spinner spCountry, spStyle;

    private RadioService radio;
    private View miniPlayer, miniViz;
    private TextView miniName;
    private boolean bound = false;
    private boolean notificationAsked = false;

    private final ExecutorService net = Executors.newFixedThreadPool(3);
    private final RadioService.Listener listener = this::onRadioState;
    private StationLibrary library;
    private Button[] tabs;
    private int section;
    private List<RadioStation> catalog = new ArrayList<>();
    private String catalogStatus = "Chargement…";
    private final Handler ui = new Handler(Looper.getMainLooper());

    private final List<Country> countries = new ArrayList<>();
    private final List<String> styles = new ArrayList<>();
    private String selectedCountry = "";
    private String selectedTag = "";
    private boolean ready = false;
    private volatile long loadToken = 0;

    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            radio = ((RadioService.LocalBinder) binder).getService();
            bound = true;
            radio.setListener(listener);
        }
        @Override public void onServiceDisconnected(ComponentName name) {
            radio = null;
            bound = false;
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        list = findViewById(R.id.list);
        search = findViewById(R.id.search);
        status = findViewById(R.id.status);
        spCountry = findViewById(R.id.spCountry);
        spStyle = findViewById(R.id.spStyle);

        TextView btnSearch = findViewById(R.id.btnSearch);
        ImageButton btnMiniStop = findViewById(R.id.btnMiniStop);
        TextView btnMiniEq = findViewById(R.id.btnMiniEq);

        library = new StationLibrary(this);
        adapter = new StationAdapter(this, library, station -> {
            library.toggle(station);
            if (section == 1) showSection(1);
            else adapter.notifyDataSetChanged();
        });
        tabs = new Button[]{findViewById(R.id.catalog), findViewById(R.id.favorites),
                findViewById(R.id.recent)};
        for (int i = 0; i < tabs.length; i++) {
            final int index = i;
            tabs[i].setOnClickListener(v -> showSection(index));
        }
        findViewById(R.id.clearRecent).setOnClickListener(v ->
                new android.app.AlertDialog.Builder(this)
                        .setMessage("Effacer toutes les écoutes récentes ?")
                        .setNegativeButton("Annuler", null)
                        .setPositiveButton("Effacer", (dialog, which) -> {
                            library.clearRecent();
                            showSection(2);
                        }).show());
        list.setAdapter(adapter);
        showSection(savedInstanceState == null ? 0 : savedInstanceState.getInt("section"));
        list.setOnItemClickListener((parent, view, position, id) -> play(adapter.station(position)));

        btnSearch.setOnClickListener(v -> loadStations());
        search.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) { loadStations(); return true; }
            return false;
        });

        btnMiniStop.setOnClickListener(v -> {
            if (radio != null) radio.stopPlayback();
            adapter.setPlaying(null);
        });

        btnMiniEq.setOnClickListener(v -> {
            Intent i = new Intent(this, EqualizerActivity.class);
            i.putExtra("sessionId", AudioState.sessionId);
            startActivity(i);
        });

        miniPlayer = findViewById(R.id.miniPlayer);
        miniViz = findViewById(R.id.miniViz);
        miniName = findViewById(R.id.miniName);
        if (miniViz instanceof VisualizerView) {
            VisualizerView v = (VisualizerView) miniViz;
            v.setSimulate(true);
        }
        miniName.setOnClickListener(v -> {
            if (AudioState.stationName.isEmpty()) return;
            startActivity(new Intent(this, PlayerActivity.class));
        });
        findViewById(R.id.btnMiniPlay).setOnClickListener(v -> {
            if (radio != null) radio.togglePause();
        });

        applySystemInsets(findViewById(R.id.root));

        setupSpinners();
        loadFilters();
        loadStations();
        bindService(new Intent(this, RadioService.class), connection, Context.BIND_AUTO_CREATE);
        askNotificationPermission();
    }


    /** Évite que le contenu passe sous la barre d'état et la barre de navigation. */
    private void applySystemInsets(View rootView) {
        rootView.setOnApplyWindowInsetsListener((v, insets) -> {
            int top, bottom;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                android.graphics.Insets bars =
                        insets.getInsets(android.view.WindowInsets.Type.systemBars());
                top = bars.top;
                bottom = bars.bottom;
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
            }
            v.setPadding(0, top, 0, bottom);
            return insets;
        });
        rootView.requestApplyInsets();
    }

    // --------------------------------------------------------------- permis

    private void askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notificationAsked) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                notificationAsked = true;
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 10);
            }
        }
    }

    // --------------------------------------------------------------- filtres

    private void setupSpinners() {
        countries.add(new Country("Tous les pays", "", 0));
        styles.add("Tous les styles");

        ArrayAdapter<Country> ca = new ArrayAdapter<>(this,
                R.layout.spinner_item, countries);
        ca.setDropDownViewResource(R.layout.spinner_dropdown);
        spCountry.setAdapter(ca);

        ArrayAdapter<String> sa = new ArrayAdapter<>(this,
                R.layout.spinner_item, styles);
        sa.setDropDownViewResource(R.layout.spinner_dropdown);
        spStyle.setAdapter(sa);

        spCountry.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                String code = countries.get(pos).code;
                if (code.equals(selectedCountry)) return;
                selectedCountry = code;
                if (ready) loadStations();
            }
            @Override public void onNothingSelected(AdapterView<?> p) { }
        });

        spStyle.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                String tag = pos == 0 ? "" : styles.get(pos);
                if (tag.equals(selectedTag)) return;
                selectedTag = tag;
                if (ready) loadStations();
            }
            @Override public void onNothingSelected(AdapterView<?> p) { }
        });
    }

    private void loadFilters() {
        net.execute(() -> {
            List<Country> c = null;
            List<String> t = null;
            try { c = RadioApi.countries(); } catch (Exception ignored) { }
            try { t = RadioApi.tags(); } catch (Exception ignored) { }
            final List<Country> fc = c;
            final List<String> ft = t;
            ui.post(() -> {
                if (isDestroyed()) return;
                if (fc != null && !fc.isEmpty()) {
                    countries.clear();
                    countries.add(new Country("Tous les pays", "", 0));
                    countries.addAll(fc);
                    ((ArrayAdapter<?>) spCountry.getAdapter()).notifyDataSetChanged();
                }
                if (ft != null && !ft.isEmpty()) {
                    styles.clear();
                    styles.add("Tous les styles");
                    styles.addAll(ft);
                    ((ArrayAdapter<?>) spStyle.getAdapter()).notifyDataSetChanged();
                }
                ready = true;
            });
        });
    }

    // --------------------------------------------------------------- données

    private void showSection(int index) {
        boolean changed = section != index;
        section = index;
        for (int i = 0; i < tabs.length; i++) {
            tabs[i].setSelected(i == section);
            tabs[i].setTextColor(i == section ? 0xFF00171B : 0xFF9AEAF4);
            tabs[i].setBackgroundColor(i == section ? 0xFF00E5FF : 0xFF09252B);
        }
        findViewById(R.id.filters).setVisibility(index == 0 ? View.VISIBLE : View.GONE);
        List<RadioStation> items = index == 0 ? catalog :
                index == 1 ? library.favorites() : library.recent();
        adapter.setItems(items);
        if (changed) list.setSelection(0);
        findViewById(R.id.clearRecent).setVisibility(index == 2 && !items.isEmpty()
                ? View.VISIBLE : View.GONE);
        if (index == 0) status.setText(catalogStatus);
        else if (items.isEmpty()) status.setText(index == 1
                ? "Touchez ☆ dans Radios pour ajouter un favori." : "Aucune écoute récente.");
        else status.setText(items.size() + (items.size() == 1 ? " station" : " stations"));
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        out.putInt("section", section);
        super.onSaveInstanceState(out);
    }

    @Override protected void onResume() {
        super.onResume();
        if (section == 2) showSection(2);
        if (radio != null) radio.setListener(listener);
    }

    private void loadStations() {
        final long token = ++loadToken;
        final String q = search.getText().toString();
        final String country = selectedCountry, tag = selectedTag;
        catalogStatus = getString(R.string.loading);
        if (section == 0) status.setText(catalogStatus);
        net.execute(() -> {
            try {
                if (token != loadToken) return;
                final List<RadioStation> stations =
                        RadioApi.search(q, country, tag);
                ui.post(() -> {
                    if (token != loadToken || isDestroyed()) return;
                    catalog = stations;
                    catalogStatus = buildStatus(stations.size(), q);
                    if (section == 0) {
                        showSection(0);
                        list.setSelection(0);
                    }
                });
            } catch (final Exception e) {
                ui.post(() -> {
                    if (token != loadToken || isDestroyed()) return;
                    catalogStatus = "Annuaire indisponible • GO pour réessayer";
                    if (section == 0) status.setText(catalogStatus);
                });
            }
        });
    }

    private String buildStatus(int count, String query) {
        StringBuilder sb = new StringBuilder();
        sb.append(count).append(" stations");
        if (!query.trim().isEmpty()) sb.append(" • « ").append(query.trim()).append(" »");
        if (!selectedCountry.isEmpty()) {
            for (Country c : countries) {
                if (c.code.equals(selectedCountry)) { sb.append(" • ").append(c.name); break; }
            }
        }
        if (!selectedTag.isEmpty()) sb.append(" • ").append(selectedTag);
        if (selectedCountry.isEmpty() && selectedTag.isEmpty() && query.trim().isEmpty()) {
            sb.append(" • les plus écoutées");
        }
        return sb.toString();
    }

    // --------------------------------------------------------------- lecture

    private void play(RadioStation s) {
        AudioState.stationName = s.name;
        AudioState.stationCountry = s.country == null ? "" : s.country;
        AudioState.stationFavicon = s.favicon == null ? "" : s.favicon;
        AudioState.stationBitrate = s.bitrate;
        if (miniName != null) miniName.setText(s.name);
        if (miniPlayer != null) miniPlayer.setVisibility(View.VISIBLE);

        Intent i = new Intent(this, RadioService.class);
        i.setAction(RadioService.ACTION_PLAY);
        i.putExtra("country", s.country);
        i.putExtra("tags", s.tags);
        i.putExtra("codec", s.codec);
        i.putExtra("favicon", s.favicon);
        i.putExtra("name", s.name);
        i.putExtra("url", s.url);
        i.putExtra("bitrate", s.bitrate);
        startService(i);
        adapter.setPlaying(s.url);
        status.setText("Connexion : " + s.name);
    }

    private void onRadioState(int state, String station, String message) {
        if (miniName != null && station != null && !station.isEmpty()) miniName.setText(station);
        boolean active = state == RadioService.STATE_PLAYING || state == RadioService.STATE_LOADING;
        miniPlayer.setVisibility(active ? View.VISIBLE : View.GONE);
        ((ImageButton) findViewById(R.id.btnMiniPlay)).setImageResource(
                state == RadioService.STATE_PLAYING ? R.drawable.ic_pause : R.drawable.ic_play);
        if (active && radio != null) adapter.setPlaying(radio.getStationUrl());
        if (state == RadioService.STATE_PLAYING && section == 2) showSection(2);
        if (state == RadioService.STATE_IDLE && message == null) {
            adapter.setPlaying(null);
            return;
        }
        switch (state) {
            case RadioService.STATE_PLAYING:
                status.setText("▶ " + station + (message != null ? "  •  " + message : ""));
                break;
            case RadioService.STATE_LOADING:
                status.setText(station + "  •  " + (message == null ? "connexion…" : message));
                break;
            case RadioService.STATE_ERROR:
                status.setText("⚠ " + station + " : " + (message == null ? "flux indisponible" : message));
                adapter.setPlaying(null);
                break;
            default:
                status.setText(message == null ? "Arrêté" : message);
                adapter.setPlaying(null);
                break;
        }
    }

    @Override
    protected void onDestroy() {
        ++loadToken;
        if (radio != null) radio.clearListener(listener);
        super.onDestroy();
        if (bound) {
            try { unbindService(connection); } catch (Exception ignored) { }
            bound = false;
        }
        net.shutdownNow();
    }
}
