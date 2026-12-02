package com.sampmobile.launcher;

import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.fragment.app.Fragment;

import com.joom.paranoid.Obfuscate;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import com.sampmobile.launcher.download.MediafireDownloader;
import com.sampmobile.launcher.ui.GameDataImportDialog;
import com.sampmobile.launcher.ui.fragment.SettingsPageFragment;
import com.sampmobile.launcher.utils.ClientSettings;
import com.sampmobile.launcher.utils.GameDataImporter;
import com.sampmobile.launcher.utils.LauncherThemeManager;
import com.sampmobile.launcher.utils.ModManager;

/**
 * GTA SA SP launcher: single-player only.
 *
 * Shows the game-data status and a Play button that starts the game in
 * offline mode. There is no server browser and no SA-MP connect flow.
 * Game data comes from the MediaFire files.zip download or a local .zip
 * import, and lives as loose files in the app's external files directory.
 */
@Obfuscate
public class MainActivity extends AppCompatActivity implements LauncherThemeManager.ThemeListener {

    private static final String TAG_SETTINGS = "frag_settings";

    private View scrollView;
    private View settingsContainer;
    private View settingsBackButton;
    private TextView dataStatus;
    private TextView progressText;
    private ProgressBar progressBar;
    private Button playButton;
    private Button downloadButton;
    private Button importButton;
    private boolean settingsVisible = false;

    private final ExecutorService downloadExecutor = Executors.newSingleThreadExecutor();
    private final AtomicBoolean downloadCancelled = new AtomicBoolean(false);
    private volatile boolean downloading = false;

    private final ActivityResultLauncher<String[]> gameDataZipPicker =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) {
                    GameDataImportDialog.startImport(this, uri, this::refreshDataStatus);
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES);
        super.onCreate(savedInstanceState);

        Intent launchIntent = getIntent();
        if (launchIntent == null || !"sampmobile1337".equals(launchIntent.getStringExtra("extra_check"))) {
            Log.e("MainActivity", "Not joined from launcher!");
            finish();
            return;
        }

        // draw under the display cutout: the content runs edge to edge instead of leaving a black bar
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }

        // SP is offline-only, always.
        ClientSettings.prepareOfflineLaunch(this);
        ModManager.ensureDirectories(this);

        setContentView(R.layout.activity_main_sp);

        scrollView = findViewById(R.id.sp_scroll);
        settingsContainer = findViewById(R.id.sp_settings_container);
        settingsBackButton = findViewById(R.id.sp_btn_settings_back);
        dataStatus = findViewById(R.id.sp_data_status);
        progressText = findViewById(R.id.sp_progress_text);
        progressBar = findViewById(R.id.sp_progress);
        playButton = findViewById(R.id.sp_btn_play);
        downloadButton = findViewById(R.id.sp_btn_download);
        importButton = findViewById(R.id.sp_btn_import);
        ((TextView) findViewById(R.id.sp_version_text)).setText("v" + BuildConfig.VERSION_NAME);

        playButton.setOnClickListener(v -> onPlayClicked());
        downloadButton.setOnClickListener(v -> startMediafireDownload());
        importButton.setOnClickListener(v ->
                gameDataZipPicker.launch(new String[]{"application/zip", "application/octet-stream", "*/*"}));
        findViewById(R.id.sp_btn_settings).setOnClickListener(v -> showSettings());
        settingsBackButton.setOnClickListener(v -> hideSettings());
        findViewById(R.id.sp_btn_exit).setOnClickListener(v -> quitApp());

        LauncherThemeManager.addListener(this);
        onThemeColorChanged(LauncherThemeManager.getAccentColor(this));

        refreshDataStatus();
    }

    private void refreshDataStatus() {
        List<String> missing = GameDataImporter.findMissingCoreFiles(getExternalFilesDir(null));
        if (missing.isEmpty()) {
            dataStatus.setText(R.string.sp_data_ready);
            playButton.setEnabled(true);
        } else {
            dataStatus.setText(getString(R.string.sp_data_missing) + " (" + String.join(", ", missing) + ")");
            playButton.setEnabled(false);
        }
    }

    private void onPlayClicked() {
        if (!GameDataImporter.isGameDataReady(getExternalFilesDir(null))) {
            new AlertDialog.Builder(this)
                    .setTitle(R.string.sp_data_missing)
                    .setMessage(R.string.sp_no_data_play)
                    .setPositiveButton(R.string.sp_download_data, (d, w) -> startMediafireDownload())
                    .setNeutralButton(R.string.sp_import_zip, (d, w) ->
                            gameDataZipPicker.launch(new String[]{"application/zip", "application/octet-stream", "*/*"}))
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
            return;
        }
        launchGameProcess();
    }

    private void startMediafireDownload() {
        if (downloading) {
            return;
        }
        downloading = true;
        downloadCancelled.set(false);
        downloadButton.setEnabled(false);
        importButton.setEnabled(false);
        playButton.setEnabled(false);
        progressBar.setVisibility(View.VISIBLE);
        progressBar.setIndeterminate(true);
        progressText.setVisibility(View.VISIBLE);
        progressText.setText(R.string.sp_downloading);
        downloadExecutor.execute(() -> MediafireDownloader.downloadAndImport(this, new MediafireDownloader.Listener() {
            @Override
            public void onStatus(String message) {
                runOnUiThread(() -> progressText.setText(message));
            }

            @Override
            public void onProgress(int percent, int extractedFiles, String currentPath) {
                runOnUiThread(() -> {
                    if (percent >= 0) {
                        progressBar.setIndeterminate(false);
                        progressBar.setProgress(percent);
                        progressText.setText(percent + "% · " + extractedFiles + " files");
                    } else {
                        progressBar.setIndeterminate(true);
                        progressText.setText(extractedFiles + " files");
                    }
                });
            }

            @Override
            public void onFinished(GameDataImporter.ImportResult result) {
                runOnUiThread(() -> {
                    downloading = false;
                    downloadButton.setEnabled(true);
                    importButton.setEnabled(true);
                    progressBar.setVisibility(View.GONE);
                    progressText.setVisibility(View.GONE);
                    refreshDataStatus();
                    if (result.ready) {
                        Toast.makeText(MainActivity.this, R.string.sp_import_done, Toast.LENGTH_LONG).show();
                    } else if (result.cancelled) {
                        Toast.makeText(MainActivity.this, "Download cancelled", Toast.LENGTH_LONG).show();
                    } else {
                        Toast.makeText(MainActivity.this,
                                "Import finished but data is incomplete (missing: "
                                        + String.join(", ", result.missingCoreFiles) + ")",
                                Toast.LENGTH_LONG).show();
                    }
                });
            }

            @Override
            public void onError(String message) {
                runOnUiThread(() -> {
                    downloading = false;
                    downloadButton.setEnabled(true);
                    importButton.setEnabled(true);
                    progressBar.setVisibility(View.GONE);
                    progressText.setVisibility(View.GONE);
                    Toast.makeText(MainActivity.this,
                            getString(R.string.sp_download_failed, message), Toast.LENGTH_LONG).show();
                });
            }
        }, downloadCancelled));
    }

    private void showSettings() {
        Fragment frag = getSupportFragmentManager().findFragmentByTag(TAG_SETTINGS);
        if (frag == null && !getSupportFragmentManager().isStateSaved()) {
            frag = new SettingsPageFragment();
            getSupportFragmentManager().beginTransaction()
                    .setReorderingAllowed(true)
                    .add(R.id.sp_settings_container, frag, TAG_SETTINGS)
                    .commitNowAllowingStateLoss();
        }
        if (frag instanceof SettingsPageFragment) {
            ((SettingsPageFragment) frag).onPageShown();
        }
        settingsVisible = true;
        scrollView.setVisibility(View.GONE);
        settingsContainer.setVisibility(View.VISIBLE);
        settingsBackButton.setVisibility(View.VISIBLE);
    }

    private void hideSettings() {
        settingsVisible = false;
        settingsContainer.setVisibility(View.GONE);
        settingsBackButton.setVisibility(View.GONE);
        scrollView.setVisibility(View.VISIBLE);
        refreshDataStatus();
    }

    private void launchGameProcess() {
        try {
            android.app.ActivityManager am = (android.app.ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                String targetProc = getPackageName() + ":game";
                java.util.List<android.app.ActivityManager.RunningAppProcessInfo> procs = am.getRunningAppProcesses();
                boolean killed = false;
                if (procs != null) {
                    for (android.app.ActivityManager.RunningAppProcessInfo info : procs) {
                        if (targetProc.equals(info.processName) && info.pid != android.os.Process.myPid()) {
                            android.os.Process.killProcess(info.pid);
                            killed = true;
                        }
                    }
                }
                if (killed) {
                    // Wait briefly for AMS to process AppDeathRecipient so startActivity spawns a fresh :game process.
                    for (int attempt = 0; attempt < 20; ++attempt) {
                        boolean stillAlive = false;
                        java.util.List<android.app.ActivityManager.RunningAppProcessInfo> cur = am.getRunningAppProcesses();
                        if (cur != null) {
                            for (android.app.ActivityManager.RunningAppProcessInfo info : cur) {
                                if (targetProc.equals(info.processName)) {
                                    stillAlive = true;
                                    break;
                                }
                            }
                        }
                        if (!stillAlive) break;
                        try {
                            Thread.sleep(15);
                        } catch (InterruptedException ignored) {
                            Thread.currentThread().interrupt();
                            break;
                        }
                    }
                }
            }

            Intent intent = new Intent(this, com.sampmobile.game.SAMP.class);
            intent.putExtra("extra_check", "sampmobile1337");
            startActivity(intent);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Override
    public void onThemeColorChanged(int accentColor) {
        LauncherThemeManager.applyThemeToTree(getWindow().getDecorView(), accentColor);
        if (playButton != null) {
            playButton.setBackgroundTintList(ColorStateList.valueOf(accentColor));
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        ClientSettings.reloadLauncher(this);
        refreshDataStatus();
    }

    @Override
    protected void onDestroy() {
        LauncherThemeManager.removeListener(this);
        downloadExecutor.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (settingsVisible) {
            hideSettings();
            return;
        }
        quitApp();
    }

    private long quit_time = 0;

    public void quitApp() {
        if ((System.currentTimeMillis() - quit_time) > 2000) {
            Toast.makeText(this, R.string.press_again_quit, Toast.LENGTH_LONG).show();
            quit_time = System.currentTimeMillis();
        } else {
            finish();
        }
    }
}
