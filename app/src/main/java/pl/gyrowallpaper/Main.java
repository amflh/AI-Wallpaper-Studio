package pl.gyrowallpaper;

import android.app.Activity;
import android.app.WallpaperManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

public class Main extends Activity {
    private static final int PICK_IMAGE = 41;
    private static final int MODE_BOTH = 0;
    private static final int MODE_LOCK_ONLY = 1;

    private SharedPreferences prefs;
    private Palette palette;
    private ImageView preview;
    private TextView emptyPreview;
    private TextView imageStatus;
    private TextView strengthValue;
    private TextView status;
    private TextView applyButton;
    private SeekBar strengthBar;
    private RadioGroup modeGroup;

    @Override
    protected void onCreate(Bundle state) {
        prefs = getApplicationContext().getSharedPreferences("wall", MODE_PRIVATE);
        boolean dark = resolveDarkTheme();
        setTheme(dark ? android.R.style.Theme_Material_NoActionBar
                : android.R.style.Theme_Material_Light_NoActionBar);
        super.onCreate(state);

        palette = new Palette(dark);
        configureSystemBars();
        buildScreen();
        refreshPreview();
    }

    private boolean resolveDarkTheme() {
        int selected = prefs.getInt("theme", 0); // 0 system, 1 light, 2 dark
        if (selected == 1) return false;
        if (selected == 2) return true;
        int night = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return night == Configuration.UI_MODE_NIGHT_YES;
    }

    private void configureSystemBars() {
        Window window = getWindow();
        window.setStatusBarColor(palette.background);
        window.setNavigationBarColor(palette.background);
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
        if (!palette.dark) {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        window.getDecorView().setSystemUiVisibility(flags);
    }

    private void buildScreen() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(palette.background);

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(20), dp(18), dp(20), dp(28));
        scroll.addView(page);
        setContentView(scroll);

        TextView eyebrow = text("LIVE WALLPAPER STUDIO", 11, palette.accent, true);
        eyebrow.setLetterSpacing(0.16f);
        page.addView(eyebrow);

        TextView title = text("Gyro Wallpaper", 30, palette.primary, true);
        LinearLayout.LayoutParams titleParams = params(-1, -2);
        titleParams.topMargin = dp(5);
        page.addView(title, titleParams);

        TextView intro = text("Nadaj zdjęciu subtelny efekt przestrzeni.", 14, palette.muted, false);
        LinearLayout.LayoutParams introParams = params(-1, -2);
        introParams.topMargin = dp(3);
        introParams.bottomMargin = dp(18);
        page.addView(intro, introParams);

        LinearLayout appearance = card(page);
        addSectionTitle(appearance, "Wygląd", "Dopasuj interfejs do swoich ustawień.");
        Spinner themeSpinner = new Spinner(this);
        String[] themes = {"Systemowy", "Jasny", "Ciemny"};
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, themes);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        themeSpinner.setAdapter(adapter);
        themeSpinner.setSelection(prefs.getInt("theme", 0));
        themeSpinner.setBackgroundTintList(android.content.res.ColorStateList.valueOf(palette.accent));
        appearance.addView(themeSpinner, params(-1, dp(48)));
        themeSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (prefs.getInt("theme", 0) != position) {
                    prefs.edit().putInt("theme", position).apply();
                    recreate();
                }
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });

        LinearLayout imageCard = card(page);
        addSectionTitle(imageCard, "Twoja tapeta", "Wybierz zdjęcie. Zmiany zaczną działać dopiero po naciśnięciu przycisku na dole.");
        FrameLayout previewFrame = new FrameLayout(this);
        previewFrame.setBackground(round(palette.preview, palette.border, 18));
        previewFrame.setClipToOutline(true);
        preview = new ImageView(this);
        preview.setScaleType(ImageView.ScaleType.CENTER_CROP);
        previewFrame.addView(preview, new FrameLayout.LayoutParams(-1, -1));
        emptyPreview = text("Wybierz zdjęcie z galerii\naby zobaczyć podgląd", 15, palette.muted, false);
        emptyPreview.setGravity(Gravity.CENTER);
        emptyPreview.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        previewFrame.addView(emptyPreview, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout.LayoutParams previewParams = params(-1, dp(258));
        previewParams.bottomMargin = dp(12);
        imageCard.addView(previewFrame, previewParams);

        TextView chooseButton = actionButton("WYBIERZ ZDJĘCIE", false);
        imageCard.addView(chooseButton, params(-1, dp(50)));
        chooseButton.setOnClickListener(v -> chooseImage());

        imageStatus = text("", 12, palette.muted, false);
        LinearLayout.LayoutParams imageStatusParams = params(-1, -2);
        imageStatusParams.topMargin = dp(9);
        imageCard.addView(imageStatus, imageStatusParams);

        LinearLayout motionCard = card(page);
        addSectionTitle(motionCard, "Ruch żyroskopu", "Mniejsza wartość daje spokojniejszy, bardziej naturalny efekt.");
        LinearLayout valueRow = new LinearLayout(this);
        valueRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView strengthLabel = text("Intensywność", 14, palette.primary, true);
        valueRow.addView(strengthLabel, new LinearLayout.LayoutParams(0, -2, 1));
        strengthValue = text("", 13, palette.accent, true);
        valueRow.addView(strengthValue);
        motionCard.addView(valueRow);

        strengthBar = new SeekBar(this);
        strengthBar.setMax(20);
        strengthBar.setProgress(prefs.getInt("strength", 8));
        strengthBar.setProgressTintList(android.content.res.ColorStateList.valueOf(palette.accent));
        strengthBar.setThumbTintList(android.content.res.ColorStateList.valueOf(palette.accent));
        LinearLayout.LayoutParams seekParams = params(-1, dp(42));
        seekParams.topMargin = dp(2);
        motionCard.addView(strengthBar, seekParams);
        strengthValue.setText(strengthBar.getProgress() + " / 20");
        strengthBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                strengthValue.setText(value + " / 20");
                prefs.edit().putInt("strength", value).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });

        LinearLayout modeCard = card(page);
        addSectionTitle(modeCard, "Gdzie ma działać ruch?", "W trybie blokady aplikacja ustawi statyczny obraz na ekranie głównym i otworzy systemowy wybór tapety. Dostępność ruchomej tapety na blokadzie zależy od Nothing OS.");
        modeGroup = new RadioGroup(this);
        modeGroup.setOrientation(LinearLayout.VERTICAL);
        RadioButton both = radio("Oba ekrany", "Ruch na ekranie głównym i blokady", MODE_BOTH);
        RadioButton lock = radio("Tylko ekran blokady", "Statyczna tapeta główna + systemowy podgląd blokady", MODE_LOCK_ONLY);
        modeGroup.addView(both);
        modeGroup.addView(lock);
        modeGroup.check(prefs.getInt("mode", MODE_BOTH) == MODE_LOCK_ONLY ? lock.getId() : both.getId());
        modeCard.addView(modeGroup);
        modeGroup.setOnCheckedChangeListener((group, checkedId) -> {
            int mode = checkedId == lock.getId() ? MODE_LOCK_ONLY : MODE_BOTH;
            prefs.edit().putInt("mode", mode).apply();
        });

        LinearLayout infoCard = card(page);
        TextView infoTitle = text("Co robi efekt?", 15, palette.primary, true);
        infoCard.addView(infoTitle);
        TextView info = text("AI próbuje oddzielić pierwszy plan od tła. Dzięki temu obiekt i tło mogą poruszać się z różną siłą, co daje efekt warstwowej paralaksy 2.5D. To nadal nie jest pełna mapa głębi 3D; jakość wycięcia zależy od zdjęcia i dostępności modelu Google Play.", 13, palette.muted, false);
        LinearLayout.LayoutParams infoParams = params(-1, -2);
        infoParams.topMargin = dp(7);
        infoCard.addView(info, infoParams);

        applyButton = actionButton("USTAW TAPETĘ", true);
        LinearLayout.LayoutParams applyParams = params(-1, dp(54));
        applyParams.topMargin = dp(2);
        page.addView(applyButton, applyParams);
        applyButton.setOnClickListener(v -> applyWallpaper());

        status = text("", 12, palette.muted, false);
        status.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams statusParams = params(-1, -2);
        statusParams.topMargin = dp(10);
        page.addView(status, statusParams);
    }

    private RadioButton radio(String title, String subtitle, int id) {
        RadioButton button = new RadioButton(this);
        button.setId(View.generateViewId());
        button.setText(title + "\n" + subtitle);
        button.setTextColor(palette.primary);
        button.setTextSize(14);
        button.setPadding(dp(4), dp(10), dp(4), dp(10));
        button.setButtonTintList(android.content.res.ColorStateList.valueOf(palette.accent));
        return button;
    }

    private LinearLayout card(LinearLayout parent) {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(16), dp(16), dp(16), dp(16));
        layout.setBackground(round(palette.surface, palette.border, 20));
        LinearLayout.LayoutParams lp = params(-1, -2);
        lp.bottomMargin = dp(14);
        parent.addView(layout, lp);
        return layout;
    }

    private void addSectionTitle(LinearLayout parent, String title, String subtitle) {
        TextView heading = text(title, 17, palette.primary, true);
        parent.addView(heading);
        TextView detail = text(subtitle, 12, palette.muted, false);
        LinearLayout.LayoutParams lp = params(-1, -2);
        lp.topMargin = dp(4);
        lp.bottomMargin = dp(12);
        parent.addView(detail, lp);
    }

    private TextView actionButton(String caption, boolean primary) {
        TextView button = text(caption, 14, primary ? palette.buttonText : palette.primary, true);
        button.setGravity(Gravity.CENTER);
        button.setLetterSpacing(0.04f);
        button.setBackground(round(primary ? palette.accent : palette.button, primary ? palette.accent : palette.border, 14));
        button.setClickable(true);
        button.setFocusable(true);
        return button;
    }

    private TextView text(String value, int sp, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sp);
        view.setTextColor(color);
        if (bold) view.setTypeface(null, android.graphics.Typeface.BOLD);
        return view;
    }

    private GradientDrawable round(int fill, int stroke, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radius));
        d.setStroke(dp(1), stroke);
        return d;
    }

    private LinearLayout.LayoutParams params(int width, int height) {
        return new LinearLayout.LayoutParams(width, height);
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private File activeFile() { return new File(getFilesDir(), "wall.jpg"); }
    private File pendingFile() { return new File(getFilesDir(), "pending.jpg"); }
    private File activeBackgroundFile() { return new File(getFilesDir(), "wall_bg.jpg"); }
    private File activeForegroundFile() { return new File(getFilesDir(), "wall_fg.png"); }
    private File pendingBackgroundFile() { return new File(getFilesDir(), "pending_bg.jpg"); }
    private File pendingForegroundFile() { return new File(getFilesDir(), "pending_fg.png"); }

    private File displayedFile() {
        return pendingFile().exists() ? pendingFile() : activeFile();
    }

    private void chooseImage() {
        // Prefer the device's default gallery, not the document picker.
        Intent intent = new Intent(Intent.ACTION_PICK,
                android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
        intent.setType("image/*");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivityForResult(intent, PICK_IMAGE);
        } catch (android.content.ActivityNotFoundException e) {
            Intent fallback = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            fallback.setType("image/*");
            fallback.addCategory(Intent.CATEGORY_OPENABLE);
            fallback.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try {
                startActivityForResult(fallback, PICK_IMAGE);
            } catch (android.content.ActivityNotFoundException missing) {
                Toast.makeText(this, "Brak aplikacji do wyboru zdjęć.", Toast.LENGTH_LONG).show();
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICK_IMAGE || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        try {
            Bitmap bitmap = Wall.decode(getContentResolver(), data.getData());
            if (bitmap == null) throw new IOException("Nieprawidłowy obraz");
            deleteQuietly(pendingBackgroundFile());
            deleteQuietly(pendingForegroundFile());
            writeBitmap(bitmap, pendingFile());

            int maxEdge = 1536;
            float factor = Math.min(1f, maxEdge / (float) Math.max(bitmap.getWidth(), bitmap.getHeight()));
            int analysisWidth = Math.max(1, Math.round(bitmap.getWidth() * factor));
            int analysisHeight = Math.max(1, Math.round(bitmap.getHeight() * factor));
            Bitmap analysis = (analysisWidth == bitmap.getWidth() && analysisHeight == bitmap.getHeight())
                    ? bitmap : Bitmap.createScaledBitmap(bitmap, analysisWidth, analysisHeight, true);
            if (analysis != bitmap) bitmap.recycle();

            refreshPreview();
            applyButton.setEnabled(false);
            applyButton.setAlpha(0.45f);
            imageStatus.setText("AI ODDZIELA OBIEKT OD TŁA…");
            status.setText("Przygotowuję warstwy obrazu. Pierwsza analiza może potrwać dłużej, bo model może się pobierać.");
            SubjectLayers.process(getApplicationContext(), analysis,
                    pendingBackgroundFile(), pendingForegroundFile(),
                    (success, message) -> {
                        if (isFinishing() || isDestroyed()) return;
                        refreshPreview();
                        status.setText(message + " Tapeta zmieni się dopiero po naciśnięciu „Ustaw tapetę”.");
                        if (!success) imageStatus.setText("ZDJĘCIE GOTOWE · STANDARDOWY RUCH");
                    });
        } catch (Exception e) {
            Toast.makeText(this, "Nie udało się odczytać zdjęcia.", Toast.LENGTH_LONG).show();
        }
    }

    private void writeBitmap(Bitmap bitmap, File destination) throws IOException {
        File temporary = new File(getFilesDir(), destination.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(temporary)) {
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 94, out)) throw new IOException("Nie można zapisać obrazu");
            out.flush();
        }
        if (destination.exists() && !destination.delete()) throw new IOException("Nie można zastąpić pliku");
        if (!temporary.renameTo(destination)) {
            copy(temporary, destination);
            if (!temporary.delete()) temporary.deleteOnExit();
        }
    }

    private void copy(File source, File destination) throws IOException {
        try (InputStream in = new FileInputStream(source);
             FileOutputStream out = new FileOutputStream(destination)) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
            out.flush();
        }
    }

    private void deleteQuietly(File file) {
        if (file != null && file.exists() && !file.delete()) file.deleteOnExit();
    }

    private void refreshPreview() {
        File file = displayedFile();
        Bitmap bitmap = file.exists() ? BitmapFactory.decodeFile(file.getAbsolutePath()) : null;
        preview.setImageBitmap(bitmap);
        emptyPreview.setVisibility(bitmap == null ? View.VISIBLE : View.GONE);
        if (imageStatus != null) {
            if (pendingFile().exists() && pendingForegroundFile().exists()) imageStatus.setText("OBIEKT ODDZIELONY PRZEZ AI · CZEKA NA ZATWIERDZENIE");
            else if (pendingFile().exists()) imageStatus.setText("WYBRANE ZDJĘCIE · CZEKA NA ZATWIERDZENIE");
            else if (activeFile().exists() && activeForegroundFile().exists()) imageStatus.setText("AKTYWNA TAPETA · EFEKT WARSTWOWY 2.5D");
            else if (activeFile().exists()) imageStatus.setText("AKTUALNIE UŻYWANA TAPETA");
            else imageStatus.setText("NIE WYBRANO JESZCZE ZDJĘCIA");
        }
        applyButton.setEnabled(bitmap != null);
        applyButton.setAlpha(bitmap != null ? 1f : 0.45f);
    }

    private void applyWallpaper() {
        if (!pendingFile().exists() && !activeFile().exists()) {
            Toast.makeText(this, "Najpierw wybierz zdjęcie.", Toast.LENGTH_SHORT).show();
            return;
        }

        try {
            if (pendingFile().exists()) {
                copy(pendingFile(), activeFile());
                if (!pendingFile().delete()) pendingFile().deleteOnExit();
                if (pendingBackgroundFile().exists() && pendingForegroundFile().exists()) {
                    copy(pendingBackgroundFile(), activeBackgroundFile());
                    copy(pendingForegroundFile(), activeForegroundFile());
                } else {
                    deleteQuietly(activeBackgroundFile());
                    deleteQuietly(activeForegroundFile());
                }
                deleteQuietly(pendingBackgroundFile());
                deleteQuietly(pendingForegroundFile());
            }

            int mode = prefs.getInt("mode", MODE_BOTH);
            ComponentName component = new ComponentName(this, Wall.class);
            if (mode == MODE_LOCK_ONLY) {
                Bitmap bitmap = BitmapFactory.decodeFile(activeFile().getAbsolutePath());
                if (bitmap == null) throw new IOException("Nie można otworzyć tapety");
                WallpaperManager manager = WallpaperManager.getInstance(this);
                manager.setBitmap(bitmap, null, true, WallpaperManager.FLAG_SYSTEM);
                bitmap.recycle();
                Intent intent = new Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER);
                intent.putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, component);
                startActivity(intent);
                status.setText("Ekran główny ustawiono statycznie. W podglądzie systemowym wybierz ekran blokady, jeśli Nothing OS udostępnia taką opcję. Android może nie obsługiwać osobnej ruchomej tapety tylko na blokadzie.");
                Toast.makeText(this, "Wybierz ekran blokady w podglądzie systemowym, jeśli ta opcja jest dostępna.", Toast.LENGTH_LONG).show();
                refreshPreview();
            } else {
                Intent intent = new Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER);
                intent.putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, component);
                startActivity(intent);
                status.setText("W podglądzie systemowym wybierz, gdzie ustawić tapetę.");
                refreshPreview();
            }
        } catch (Exception e) {
            Toast.makeText(this, "Nie udało się ustawić tapety: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private static final class Palette {
        final boolean dark;
        final int background, surface, preview, button, border, primary, muted, accent, buttonText;
        Palette(boolean dark) {
            this.dark = dark;
            if (dark) {
                background = Color.rgb(13, 17, 23);
                surface = Color.rgb(23, 30, 40);
                preview = Color.rgb(9, 13, 18);
                button = Color.rgb(37, 46, 58);
                border = Color.rgb(48, 60, 75);
                primary = Color.rgb(241, 245, 249);
                muted = Color.rgb(157, 170, 185);
                accent = Color.rgb(91, 211, 190);
                buttonText = Color.rgb(9, 28, 27);
            } else {
                background = Color.rgb(242, 245, 248);
                surface = Color.WHITE;
                preview = Color.rgb(229, 235, 239);
                button = Color.rgb(235, 240, 244);
                border = Color.rgb(218, 226, 232);
                primary = Color.rgb(24, 35, 45);
                muted = Color.rgb(100, 114, 127);
                accent = Color.rgb(0, 130, 116);
                buttonText = Color.WHITE;
            }
        }
    }
}
