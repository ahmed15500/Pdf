package com.ahmed.paperbat;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.graphics.pdf.PdfRenderer;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;

public class MainActivity extends Activity {
    private static final String TAG = "Paperbat";
    private static final int BG = 0xFF1C1E21, SURF = 0xFF242526, TXT = 0xFFE4E6EB;
    private static final int MUT = 0xFFB0B3B8, ACC = 0xFF7B2FF7, SOFT = 0xFF2D2145;
    private static final int BORD = 0xFF3A3B3C, LIGHT_ACC = 0xFFC5A5FF;

    private static final int PICK_READER = 1, PICK_MERGE = 10, PICK_COMPRESS = 11;
    private static final int PICK_SIGN = 12, PICK_PNG = 13, PICK_SPLIT = 14, PICK_MARK = 15;

    private enum Screen { HOME, TOOLS, LOADING, READER, SIGN }
    private enum OpenFor { READER, SIGN, MARK }

    private final ExecutorService readerWorker = Executors.newSingleThreadExecutor();
    private final ExecutorService exportWorker = Executors.newSingleThreadExecutor();
    private final Map<Integer, List<Path>> marks = new HashMap<>();

    // The file and its pages are opened and closed exclusively on readerWorker.
    private PdfRenderer renderer;

    private Screen screen;
    private LinearLayout root;
    private PdfFiles files;
    private AppUpdates updates;
    private Uri document;
    private String documentName;
    private int documentRequest;
    private int renderRequest;
    private Future<?> pendingRender;
    private int page;
    private int pages;
    private float zoom = 1f;
    private boolean marking;
    private PdfPageView pageView;
    private TextView pageInfo;
    private Button previous;
    private Button next;
    private ProgressDialog jobDialog;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        files = new PdfFiles(this);
        updates = new AppUpdates(this);
        root = column();
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackgroundColor(BG);
        setContentView(root);

        if (state != null && state.getString("document") != null) {
            openPdf(Uri.parse(state.getString("document")), OpenFor.READER,
                    state.getInt("page"), state.getFloat("zoom", 1f));
        } else if (Intent.ACTION_VIEW.equals(getIntent().getAction()) && getIntent().getData() != null) {
            Uri uri = getIntent().getData();
            persist(uri, getIntent().getFlags());
            openPdf(uri, OpenFor.READER, 0, 1f);
        } else {
            showHome();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        updates.onResume();
    }

    @Override
    protected void onPause() {
        updates.onPause();
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (document != null) {
            state.putString("document", document.toString());
            state.putInt("page", page);
            state.putFloat("zoom", zoom);
        }
    }

    @Override
    protected void onDestroy() {
        stopRendering();
        readerWorker.execute(this::closeRenderer);
        readerWorker.shutdown();
        exportWorker.shutdown();
        if (jobDialog != null) {
            jobDialog.dismiss();
        }
        updates.destroy();
        super.onDestroy();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private TextView text(String label, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(label);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) {
            view.setTypeface(Typeface.DEFAULT_BOLD);
        }
        return view;
    }

    private GradientDrawable background(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }

    private Button button(String label, boolean primary) {
        Button view = new Button(this);
        view.setText(label);
        view.setTextColor(primary ? Color.WHITE : TXT);
        view.setAllCaps(false);
        view.setTextSize(13);
        view.setMinWidth(0);
        view.setMinimumWidth(0);
        pad(view, 8, 0, 8, 0);
        view.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x25FFFFFF),
                background(primary ? ACC : SURF, 24), null));
        return view;
    }

    private LinearLayout column() {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }

    private LinearLayout row() {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.HORIZONTAL);
        view.setGravity(Gravity.CENTER_VERTICAL);
        return view;
    }

    private void pad(View view, int start, int top, int end, int bottom) {
        view.setPaddingRelative(dp(start), dp(top), dp(end), dp(bottom));
    }

    private void begin(Screen newScreen) {
        stopRendering();
        screen = newScreen;
        root.removeAllViews();
        pageView = null;
    }

    private void header(String title, String subtitle) {
        LinearLayout bar = row();
        pad(bar, 20, 18, 20, 10);
        TextView logo = text("🦇", 20, Color.WHITE, true);
        logo.setGravity(Gravity.CENTER);
        logo.setBackground(background(ACC, 10));
        bar.addView(logo, new LinearLayout.LayoutParams(dp(40), dp(40)));

        LinearLayout labels = column();
        pad(labels, 12, 0, 0, 0);
        TextView heading = text(title, 20, TXT, true);
        heading.setMaxLines(1);
        heading.setEllipsize(TextUtils.TruncateAt.END);
        labels.addView(heading);
        labels.addView(text(subtitle, 12, MUT, false));
        bar.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(bar);
    }

    private void bottomButton(Button view, int bottom) {
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1, -2);
        layout.setMargins(dp(20), dp(4), dp(20), dp(bottom));
        root.addView(view, layout);
    }

    private void addAction(LinearLayout container, Button action) {
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(0, -2, 1);
        layout.setMarginStart(dp(3));
        layout.setMarginEnd(dp(3));
        container.addView(action, layout);
    }

    private void showHome() {
        documentRequest++;
        document = null;
        marks.clear();
        begin(Screen.HOME);
        readerWorker.execute(this::closeRenderer);
        header("ملفاتي", "Paperbat · ملفاتك على جهازك");

        EditText search = new EditText(this);
        search.setHint("ابحث باسم الملف");
        search.setHintTextColor(MUT);
        search.setTextColor(TXT);
        search.setSingleLine(true);
        search.setBackground(background(SURF, 24));
        pad(search, 16, 10, 16, 10);
        LinearLayout.LayoutParams searchLayout = new LinearLayout.LayoutParams(-1, -2);
        searchLayout.setMargins(dp(20), dp(8), dp(20), dp(8));
        root.addView(search, searchLayout);

        ScrollView scroll = new ScrollView(this);
        LinearLayout list = column();
        pad(list, 20, 4, 20, 4);
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        List<String[]> recent = recents();
        Runnable fill = () -> {
            list.removeAllViews();
            String query = search.getText().toString().trim().toLowerCase(Locale.ROOT);
            for (String[] item : recent) {
                if (!item[1].toLowerCase(Locale.ROOT).contains(query)) {
                    continue;
                }
                LinearLayout entry = row();
                pad(entry, 0, 12, 0, 12);
                TextView badge = text("PDF", 10, LIGHT_ACC, true);
                badge.setGravity(Gravity.CENTER);
                badge.setBackground(background(SOFT, 6));
                entry.addView(badge, new LinearLayout.LayoutParams(dp(40), dp(50)));

                LinearLayout labels = column();
                pad(labels, 12, 0, 0, 0);
                labels.addView(text(item[1], 14, TXT, true));
                labels.addView(text(item[2], 12, MUT, false));
                entry.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
                entry.setOnClickListener(view -> openPdf(Uri.parse(item[0]), OpenFor.READER, 0, 1f));
                list.addView(entry);

                View divider = new View(this);
                divider.setBackgroundColor(BORD);
                list.addView(divider, new LinearLayout.LayoutParams(-1, dp(1)));
            }
            if (list.getChildCount() == 0) {
                String message = query.isEmpty()
                        ? "الملفات اللي تفتحها هتظهر هنا. دوس «افتح ملف» واختار PDF."
                        : "مفيش ملف بالاسم ده";
                list.addView(text(message, 14, MUT, false));
            }
        };
        fill.run();
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence value, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence value, int start, int before, int count) {
                fill.run();
            }

            @Override
            public void afterTextChanged(Editable value) {}
        });

        Button tools = button("الأدوات", false);
        tools.setOnClickListener(view -> showTools());
        bottomButton(tools, 4);
        Button open = button("+ افتح ملف", true);
        open.setOnClickListener(view -> pick(PICK_READER, false));
        bottomButton(open, 16);
    }

    private void showTools() {
        begin(Screen.TOOLS);
        header("الأدوات", "كلها تشتغل أوفلاين");
        String[][] cards = {
                {"⧉", "دمج", "اجمع ملفين أو أكتر"},
                {"◍", "ضغط", "صغّر حجم نسخة من الملف"},
                {"✍", "توقيع", "وقّع بإصبعك"},
                {"⇄", "تحويل لصور", "كل صفحة صورة PNG"},
                {"✂", "تقسيم", "احفظ نطاق صفحات"},
                {"✎", "تعليم", "علّم على الصفحات واحفظ"}
        };
        Runnable[] actions = {
                () -> pick(PICK_MERGE, true),
                () -> pick(PICK_COMPRESS, false),
                () -> {
                    if (document == null) {
                        pick(PICK_SIGN, false);
                    } else {
                        showSignature();
                    }
                },
                () -> pick(PICK_PNG, false),
                () -> pick(PICK_SPLIT, false),
                () -> {
                    if (document == null) {
                        pick(PICK_MARK, false);
                    } else {
                        marking = true;
                        showReader();
                    }
                }
        };

        ScrollView scroll = new ScrollView(this);
        LinearLayout grid = column();
        pad(grid, 16, 8, 16, 8);
        scroll.addView(grid);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        for (int i = 0; i < cards.length; i += 2) {
            LinearLayout group = row();
            for (int j = i; j < i + 2; j++) {
                LinearLayout card = column();
                pad(card, 16, 14, 16, 14);
                card.setBackground(background(SURF, 16));
                card.addView(text(cards[j][0], 20, LIGHT_ACC, true));
                card.addView(text(cards[j][1], 14, TXT, true));
                card.addView(text(cards[j][2], 12, MUT, false));
                Runnable action = actions[j];
                card.setOnClickListener(view -> action.run());
                LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(0, -2, 1);
                layout.setMargins(dp(4), dp(4), dp(4), dp(4));
                group.addView(card, layout);
            }
            grid.addView(group);
        }

        Button back = button(document == null ? "رجوع لملفاتي" : "رجوع للملف", false);
        back.setOnClickListener(view -> onBackPressed());
        bottomButton(back, 16);
    }

    private void pick(int request, boolean multiple) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.setType("application/pdf");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple);
        try {
            startActivityForResult(intent, request);
        } catch (ActivityNotFoundException e) {
            toast("مش لاقي تطبيق الملفات على الجهاز");
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (updates.onActivityResult(request)) {
            return;
        }
        if (result != RESULT_OK || data == null) {
            return;
        }
        Uri uri = data.getData();
        if (request == PICK_MERGE) {
            List<Uri> sources = new ArrayList<>();
            ClipData selection = data.getClipData();
            if (selection != null) {
                for (int i = 0; i < selection.getItemCount(); i++) {
                    Uri file = selection.getItemAt(i).getUri();
                    if (file != null && !sources.contains(file)) {
                        sources.add(file);
                    }
                }
            } else if (uri != null) {
                sources.add(uri);
            }
            if (sources.size() < 2) {
                toast("اضغط مطوّلًا على أول ملف واختار ملفين على الأقل");
            } else {
                export("بدمج الملفات…", () -> files.merge(sources));
            }
            return;
        }
        if (uri == null) {
            return;
        }

        switch (request) {
            case PICK_READER:
            case PICK_SIGN:
            case PICK_MARK:
                persist(uri, data.getFlags());
                OpenFor mode = request == PICK_SIGN ? OpenFor.SIGN
                        : request == PICK_MARK ? OpenFor.MARK : OpenFor.READER;
                openPdf(uri, mode, 0, 1f);
                break;
            case PICK_COMPRESS:
                export("بضغط الملف…", () -> files.compress(uri));
                break;
            case PICK_PNG:
                work("بحوّل لصور…", () -> files.toImages(uri),
                        count -> toast("اتحفظ " + count + " صورة في التنزيلات / Paperbat"));
                break;
            case PICK_SPLIT:
                splitDialog(uri);
                break;
            default:
                break;
        }
    }

    private void persist(Uri uri, int flags) {
        if ((flags & Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) == 0) {
            return;
        }
        try {
            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException ignored) {
            // External viewers can grant temporary access only.
        }
    }

    private List<String[]> recents() {
        List<String[]> files = new ArrayList<>();
        try {
            JSONArray entries = new JSONArray(getSharedPreferences("p", MODE_PRIVATE).getString("rec", "[]"));
            for (int i = 0; i < entries.length(); i++) {
                JSONObject item = entries.optJSONObject(i);
                if (item != null && item.has("u") && item.has("n")) {
                    files.add(new String[]{item.optString("u"), item.optString("n"), item.optString("m")});
                }
            }
        } catch (JSONException ignored) {
            // Older or incomplete history should not prevent opening the app.
        }
        return files;
    }

    private void addRecent(Uri uri, String name, int pageCount) {
        List<String[]> items = recents();
        items.removeIf(item -> item[0].equals(uri.toString()));
        items.add(0, new String[]{uri.toString(), name, pageCount + " صفحة"});
        saveRecents(items);
    }

    private void saveRecents(List<String[]> items) {
        JSONArray entries = new JSONArray();
        try {
            for (int i = 0; i < Math.min(30, items.size()); i++) {
                String[] item = items.get(i);
                entries.put(new JSONObject().put("u", item[0]).put("n", item[1]).put("m", item[2]));
            }
        } catch (JSONException e) {
            Log.w(TAG, "Could not save recent files", e);
            return;
        }
        getSharedPreferences("p", MODE_PRIVATE).edit().putString("rec", entries.toString()).apply();
    }

    private void closeRenderer() {
        if (renderer != null) {
            try {
                renderer.close();
            } catch (RuntimeException e) {
                Log.w(TAG, "Could not close PDF", e);
            } finally {
                renderer = null;
            }
        }
    }

    private void openPdf(Uri uri, OpenFor mode, int initialPage, float initialZoom) {
        int request = ++documentRequest;
        boolean fromTools = screen == Screen.TOOLS;
        begin(Screen.LOADING);
        document = null;
        marks.clear();
        header("بفتح الملف…", "Paperbat");
        root.addView(new ProgressBar(this), new LinearLayout.LayoutParams(-1, dp(48)));
        readerWorker.execute(() -> {
            closeRenderer();
            try {
                renderer = files.open(uri);
                int count = renderer.getPageCount();
                if (count == 0) {
                    throw new IOException("الملف مفيهوش صفحات");
                }
                String name = files.nameOf(uri);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || request != documentRequest) {
                        return;
                    }
                    document = uri;
                    documentName = name;
                    pages = count;
                    page = Math.max(0, Math.min(initialPage, count - 1));
                    zoom = Math.max(1f, Math.min(3f, initialZoom));
                    marking = mode == OpenFor.MARK;
                    addRecent(uri, name, count);
                    if (mode == OpenFor.SIGN) {
                        showSignature();
                    } else {
                        showReader();
                    }
                });
            } catch (Exception e) {
                closeRenderer();
                Log.w(TAG, "Could not open PDF", e);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || request != documentRequest) {
                        return;
                    }
                    if (e instanceof SecurityException) {
                        List<String[]> items = recents();
                        items.removeIf(item -> item[0].equals(uri.toString()));
                        saveRecents(items);
                    }
                    if (fromTools) {
                        showTools();
                    } else {
                        showHome();
                    }
                    toast(errorMessage(e, "مش قادر أفتح الملف. تأكد إنه PDF سليم وموجود على الجهاز."));
                });
            }
        });
    }

    private void showReader() {
        begin(Screen.READER);
        header(documentName, "قارئ PDF");
        pageInfo = text("", 13, MUT, false);
        pageInfo.setGravity(Gravity.CENTER);
        root.addView(pageInfo);

        pageView = new PdfPageView(this);
        root.addView(pageView, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout navigation = row();
        pad(navigation, 8, 6, 8, 4);
        previous = button("السابق", false);
        previous.setOnClickListener(view -> changePage(-1));
        next = button("التالي", false);
        next.setOnClickListener(view -> changePage(1));
        Button zoomIn = button("+", false);
        zoomIn.setContentDescription("تكبير");
        zoomIn.setOnClickListener(view -> changeZoom(1.3f));
        Button zoomOut = button("−", false);
        zoomOut.setContentDescription("تصغير");
        zoomOut.setOnClickListener(view -> changeZoom(1f / 1.3f));
        for (Button action : new Button[]{previous, zoomIn, zoomOut, next}) {
            addAction(navigation, action);
        }
        root.addView(navigation);

        LinearLayout actions = row();
        pad(actions, 8, 4, 8, 10);
        Button mark = button(marking ? "إيقاف الرسم" : "تعليم", false);
        Button sign = button("توقيع", false);
        sign.setOnClickListener(view -> showSignature());
        Button tools = button("أدوات", false);
        tools.setOnClickListener(view -> showTools());
        Button home = button("ملفاتي", false);
        home.setOnClickListener(view -> showHome());
        for (Button action : new Button[]{mark, sign, tools, home}) {
            addAction(actions, action);
        }
        root.addView(actions);

        Button save = button("حفظ التعليم كملف جديد", true);
        save.setVisibility(marking || hasMarks() ? View.VISIBLE : View.GONE);
        save.setOnClickListener(view -> saveMarks());
        bottomButton(save, 12);
        mark.setOnClickListener(view -> {
            marking = !marking;
            pageView.setMarking(marking);
            mark.setText(marking ? "إيقاف الرسم" : "تعليم");
            save.setVisibility(marking || hasMarks() ? View.VISIBLE : View.GONE);
        });
        updatePage();
    }

    private void changePage(int direction) {
        int target = page + direction;
        if (target >= 0 && target < pages) {
            page = target;
            updatePage();
        }
    }

    private void changeZoom(float multiplier) {
        float target = Math.max(1f, Math.min(3f, zoom * multiplier));
        if (target != zoom) {
            zoom = target;
            pageView.setZoom(zoom);
            requestPage();
        }
    }

    private void updatePage() {
        pageInfo.setText("صفحة " + (page + 1) + " من " + pages);
        previous.setEnabled(page > 0);
        previous.setAlpha(page > 0 ? 1f : 0.55f);
        next.setEnabled(page < pages - 1);
        next.setAlpha(page < pages - 1 ? 1f : 0.55f);
        pageView.setContentDescription(pageInfo.getText());
        pageView.showPage(marks.computeIfAbsent(page, index -> new ArrayList<>()), zoom);
        pageView.setMarking(marking);
        requestPage();
    }

    private void stopRendering() {
        renderRequest++;
        if (pendingRender != null) {
            pendingRender.cancel(false);
            pendingRender = null;
        }
    }

    private void requestPage() {
        stopRendering();
        int request = renderRequest;
        int index = page;
        float scale = zoom * 1.6f;
        PdfPageView target = pageView;
        pendingRender = readerWorker.submit(() -> {
            try {
                Bitmap bitmap = PdfFiles.render(renderer, index, scale);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || request != renderRequest || target != pageView) {
                        bitmap.recycle();
                        return;
                    }
                    target.setBitmap(bitmap);
                });
            } catch (RuntimeException e) {
                Log.w(TAG, "Could not render PDF page " + index, e);
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed() && request == renderRequest && target == pageView) {
                        toast("الصفحة دي ما اتعرضتش. جرّب صفحة تانية.");
                    }
                });
            }
        });
    }

    private boolean hasMarks() {
        return marks.values().stream().anyMatch(paths -> !paths.isEmpty());
    }

    private void saveMarks() {
        if (!hasMarks()) {
            toast("علّم على صفحة الأول");
            return;
        }
        Uri source = document;
        Map<Integer, List<Path>> snapshot = new HashMap<>();
        for (Map.Entry<Integer, List<Path>> entry : marks.entrySet()) {
            List<Path> paths = new ArrayList<>();
            for (Path path : entry.getValue()) {
                paths.add(new Path(path));
            }
            snapshot.put(entry.getKey(), paths);
        }
        export("بحفظ التعليم…", () -> files.mark(source, snapshot));
    }

    private void showSignature() {
        begin(Screen.SIGN);
        header("وقّع هنا", "التوقيع هيتحط أسفل آخر صفحة");
        Bitmap signature = Bitmap.createBitmap(900, 450, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(signature);
        Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        ink.setColor(0xFF2D2145);
        ink.setStrokeWidth(7f);
        ink.setStrokeCap(Paint.Cap.ROUND);

        ImageView pad = new ImageView(this);
        pad.setImageBitmap(signature);
        pad.setScaleType(ImageView.ScaleType.FIT_CENTER);
        pad.setBackgroundColor(0xFFF2EFF7);
        pad.setContentDescription("مساحة رسم التوقيع");
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1, 0, 1);
        layout.setMargins(dp(20), dp(12), dp(20), dp(12));
        root.addView(pad, layout);

        Button apply = button("حفظ التوقيع", true);
        apply.setEnabled(false);
        apply.setAlpha(0.55f);
        float[] last = new float[2];
        boolean[] drawing = {false};
        Matrix inverse = new Matrix();
        pad.setOnTouchListener((view, event) -> {
            if (!pad.getImageMatrix().invert(inverse)) {
                return false;
            }
            float[] point = {event.getX(), event.getY()};
            inverse.mapPoints(point);
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (point[0] < 0 || point[1] < 0 || point[0] >= signature.getWidth()
                            || point[1] >= signature.getHeight()) {
                        return false;
                    }
                    drawing[0] = true;
                    canvas.drawPoint(point[0], point[1], ink);
                    apply.setEnabled(true);
                    apply.setAlpha(1f);
                    break;
                case MotionEvent.ACTION_MOVE:
                case MotionEvent.ACTION_UP:
                    if (!drawing[0]) {
                        return false;
                    }
                    canvas.drawLine(last[0], last[1], point[0], point[1], ink);
                    if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                        drawing[0] = false;
                        view.performClick();
                    }
                    break;
                case MotionEvent.ACTION_CANCEL:
                    drawing[0] = false;
                    return true;
                default:
                    return true;
            }
            last[0] = point[0];
            last[1] = point[1];
            pad.invalidate();
            return true;
        });

        Button clear = button("امسح", false);
        clear.setOnClickListener(view -> {
            signature.eraseColor(Color.TRANSPARENT);
            pad.invalidate();
            apply.setEnabled(false);
            apply.setAlpha(0.55f);
        });
        Button back = button("رجوع", false);
        back.setOnClickListener(view -> showReader());
        apply.setOnClickListener(view -> {
            Uri source = document;
            Bitmap snapshot = signature.copy(Bitmap.Config.ARGB_8888, false);
            export("بحفظ التوقيع…", () -> {
                try {
                    return files.sign(source, snapshot);
                } finally {
                    snapshot.recycle();
                }
            });
        });

        LinearLayout controls = row();
        pad(controls, 14, 4, 14, 16);
        addAction(controls, back);
        addAction(controls, clear);
        addAction(controls, apply);
        root.addView(controls);
    }

    private void splitDialog(Uri uri) {
        LinearLayout fields = column();
        pad(fields, 20, 8, 20, 8);
        EditText from = new EditText(this);
        from.setHint("من صفحة");
        from.setInputType(InputType.TYPE_CLASS_NUMBER);
        EditText to = new EditText(this);
        to.setHint("إلى صفحة");
        to.setInputType(InputType.TYPE_CLASS_NUMBER);
        fields.addView(from);
        fields.addView(to);

        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("تقسيم").setView(fields)
                .setPositiveButton("افصل", null).setNegativeButton("إلغاء", null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            try {
                int first = Integer.parseInt(from.getText().toString().trim());
                int last = Integer.parseInt(to.getText().toString().trim());
                if (first < 1 || last < first) {
                    to.setError("اكتب نطاق صفحات بالترتيب ويبدأ من 1 أو أكتر");
                    return;
                }
                dialog.dismiss();
                export("بفصل الصفحات…", () -> files.split(uri, first, last));
            } catch (NumberFormatException e) {
                toast("اكتب أرقام الصفحات");
            }
        });
    }

    private void export(String message, Callable<Uri> job) {
        work(message, job, uri -> new AlertDialog.Builder(this)
                .setTitle("اتحفظ في التنزيلات")
                .setMessage(files.nameOf(uri) + "\nPaperbat")
                .setPositiveButton("افتح", (dialog, which) -> openPdf(uri, OpenFor.READER, 0, 1f))
                .setNeutralButton("مشاركة", (dialog, which) -> share(uri))
                .setNegativeButton("تمام", null)
                .show());
    }

    private void share(Uri uri) {
        Intent intent = new Intent(Intent.ACTION_SEND).setType("application/pdf");
        intent.putExtra(Intent.EXTRA_STREAM, uri);
        intent.setClipData(ClipData.newRawUri("PDF", uri));
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(intent, "مشاركة PDF"));
    }

    private <T> void work(String message, Callable<T> job, Consumer<T> complete) {
        jobDialog = ProgressDialog.show(this, "Paperbat", message, true, false);
        exportWorker.execute(() -> {
            try {
                T result = job.call();
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        jobDialog.dismiss();
                        jobDialog = null;
                        complete.accept(result);
                    }
                });
            } catch (Exception e) {
                Log.w(TAG, "Could not export PDF", e);
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        jobDialog.dismiss();
                        jobDialog = null;
                        toast(errorMessage(e, "ما نفعش نحفظ النتيجة. تأكد من الملف والمساحة المتاحة."));
                    }
                });
            }
        });
    }

    private String errorMessage(Exception error, String fallback) {
        if (error instanceof SecurityException) {
            return "اسمح للتطبيق يفتح الملف من اختيار الملفات مرة تانية";
        }
        String message = error.getMessage();
        if (error instanceof IOException && message != null
                && message.codePoints().anyMatch(code -> Character.UnicodeScript.of(code) == Character.UnicodeScript.ARABIC)) {
            return message;
        }
        return fallback;
    }

    void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    @Override
    public void onBackPressed() {
        switch (screen) {
            case HOME:
                super.onBackPressed();
                break;
            case SIGN:
                showReader();
                break;
            case TOOLS:
                if (document != null) {
                    showReader();
                } else {
                    showHome();
                }
                break;
            default:
                showHome();
                break;
        }
    }
}
