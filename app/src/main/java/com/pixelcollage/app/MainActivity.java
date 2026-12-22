package com.pixelcollage.app;

import android.Manifest;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.graphics.Paint;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Size;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Space;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends android.app.Activity {
    private static final int PICK_IMAGES = 1001;
    private static final int REQUEST_MEDIA_PERMISSION = 1002;
    private static final String STATE_IMAGE_URIS = "imageUris";
    private static final String STATE_COLUMNS = "columns";
    private final ArrayList<Uri> imageUris = new ArrayList<>();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private LinearLayout root;
    private CollagePreview preview;
    private int previewGeneration;
    private TextView countText;
    private TextView layoutText;
    private Button clearButton;
    private Button exportButton;
    private Button compactExportButton;
    private ProgressBar progressBar;
    private int columns = 2;
    private boolean exporting;

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            ArrayList<String> savedUris = savedInstanceState.getStringArrayList(STATE_IMAGE_URIS);
            if (savedUris != null) {
                for (String uri : savedUris) {
                    imageUris.add(Uri.parse(uri));
                }
            }
            columns = savedInstanceState.getInt(STATE_COLUMNS, columns);
        }
        buildUi();
        refreshPreview();
    }

    @Override protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        ArrayList<String> savedUris = new ArrayList<>(imageUris.size());
        for (Uri uri : imageUris) {
            savedUris.add(uri.toString());
        }
        outState.putStringArrayList(STATE_IMAGE_URIS, savedUris);
        outState.putInt(STATE_COLUMNS, columns);
    }

    private int dp(float value) { return (int) (value * getResources().getDisplayMetrics().density + 0.5f); }

    private TextView label(String text, float size, int color) {
        TextView view = new TextView(this);
        view.setText(text); view.setTextSize(size); view.setTextColor(color);
        view.setFontFeatureSettings("kern");
        return view;
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(18), dp(20), dp(28)); root.setBackgroundColor(Color.rgb(20,23,22));
        scroll.addView(root); setContentView(scroll);

        LinearLayout titleRow = new LinearLayout(this); titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = label("全像拼图", 30, Color.rgb(233,238,231)); title.setTypeface(null, 1);
        titleRow.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView badge = label("原生 · 高清", 12, Color.rgb(216,250,131)); badge.setGravity(Gravity.CENTER);
        badge.setPadding(dp(12), dp(7), dp(12), dp(7)); badge.setBackgroundResource(com.pixelcollage.app.R.drawable.rounded_button_dark);
        titleRow.addView(badge); root.addView(titleRow);
        root.addView(label("把每一张照片完整放进画布，按你的方式排成一张清晰大图。", 14, Color.rgb(156,166,157)), new LinearLayout.LayoutParams(-1, -2));

        Space gap = new Space(this); root.addView(gap, new LinearLayout.LayoutParams(1, dp(20)));
        Button choose = button("＋  添加相册图片", true);
        choose.setOnClickListener(v -> openPicker());
        root.addView(choose, fullWidth(dp(52)));
        LinearLayout selectionRow = new LinearLayout(this);
        selectionRow.setGravity(Gravity.CENTER_VERTICAL);
        countText = label("", 13, Color.rgb(156,166,157));
        selectionRow.addView(countText, new LinearLayout.LayoutParams(0, -2, 1));
        clearButton = button("清空", false);
        clearButton.setOnClickListener(v -> clearSelection());
        selectionRow.addView(clearButton, size(dp(70), dp(44)));
        root.addView(selectionRow, fullWidth(dp(54)));

        root.addView(sectionTitle("预览画布"));
        preview = new CollagePreview(this);
        preview.setBackgroundResource(R.drawable.rounded_panel);
        root.addView(preview, new LinearLayout.LayoutParams(-1, dp(265)));

        root.addView(sectionTitle("宫格布局"));
        LinearLayout layoutRow = new LinearLayout(this); layoutRow.setGravity(Gravity.CENTER_VERTICAL);
        layoutText = label("2 列 × 自动行数", 14, Color.rgb(233,238,231)); layoutRow.addView(layoutText, new LinearLayout.LayoutParams(0, dp(48), 1));
        Button minus = smallButton("−"); Button plus = smallButton("＋");
        minus.setOnClickListener(v -> { if (columns > 1) { columns--; refreshPreview(); } });
        plus.setOnClickListener(v -> { if (columns < 6) { columns++; refreshPreview(); } });
        layoutRow.addView(minus, size(dp(46), dp(46))); addGap(layoutRow, dp(8)); layoutRow.addView(plus, size(dp(46), dp(46))); root.addView(layoutRow);
        TextView hint = label("每张图保持原始比例与方向，自动填满每一行，不留白缝。", 12, Color.rgb(156,166,157)); root.addView(hint);

        root.addView(sectionTitle("导出"));
        exportButton = button("导出高清 PNG", true);
        exportButton.setEnabled(false);
        exportButton.setOnClickListener(v -> exportImage(false));
        root.addView(exportButton, fullWidth(dp(52)));

        compactExportButton = button("导出平衡 JPG（更小）", false);
        compactExportButton.setEnabled(false);
        compactExportButton.setOnClickListener(v -> exportImage(true));
        LinearLayout.LayoutParams compactParams = fullWidth(dp(52));
        compactParams.topMargin = dp(16);
        root.addView(compactExportButton, compactParams);
        progressBar = new ProgressBar(this); progressBar.setVisibility(View.GONE); root.addView(progressBar, centered(dp(36)));
        TextView foot = label("PNG 保留原图像素 · JPG 平衡体积与清晰度", 12, Color.rgb(156,166,157)); foot.setGravity(Gravity.CENTER); root.addView(foot, fullWidth(dp(34)));
    }

    private LinearLayout.LayoutParams fullWidth(int height) { return new LinearLayout.LayoutParams(-1, height); }
    private LinearLayout.LayoutParams size(int w, int h) { return new LinearLayout.LayoutParams(w, h); }
    private LinearLayout.LayoutParams centered(int h) { LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2,h); p.gravity=Gravity.CENTER; return p; }
    private void addGap(LinearLayout parent, int width) { Space s = new Space(this); parent.addView(s, size(width,1)); }
    private TextView sectionTitle(String text) { TextView t=label(text,12,Color.rgb(156,166,157)); t.setPadding(0,dp(20),0,dp(7)); return t; }
    private Button button(String text, boolean accent) { Button b=new Button(this); b.setText(text); b.setTextSize(14); b.setTextColor(accent?Color.rgb(36,48,30):Color.rgb(233,238,231)); b.setAllCaps(false); b.setBackgroundResource(accent?R.drawable.rounded_button:R.drawable.rounded_button_dark); return b; }
    private Button smallButton(String text) { Button b=button(text,false); b.setTextSize(20); return b; }

    private void openPicker() {
        if (hasGalleryAccess()) {
            startActivityForResult(new Intent(this, GalleryPickerActivity.class), PICK_IMAGES);
            return;
        }
        String[] permissions;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            permissions = new String[]{Manifest.permission.READ_MEDIA_IMAGES,
                    Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED};
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions = new String[]{Manifest.permission.READ_MEDIA_IMAGES};
        } else {
            permissions = new String[]{Manifest.permission.READ_EXTERNAL_STORAGE};
        }
        requestPermissions(permissions, REQUEST_MEDIA_PERMISSION);
    }

    static boolean hasLimitedGalleryAccess(Context context) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
                && context.checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES)
                != PackageManager.PERMISSION_GRANTED
                && context.checkSelfPermission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
                == PackageManager.PERMISSION_GRANTED;
    }

    private boolean hasGalleryAccess() {
        String permission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                ? Manifest.permission.READ_MEDIA_IMAGES : Manifest.permission.READ_EXTERNAL_STORAGE;
        return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
                || hasLimitedGalleryAccess(this);
    }

    private void openSystemPicker() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Intent photoPicker = new Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*");
            photoPicker.putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, MediaStore.getPickImagesMaxLimit());
            try {
                startActivityForResult(photoPicker, PICK_IMAGES);
                return;
            } catch (ActivityNotFoundException ignored) {
                // Use the document picker if the device has no Photo Picker.
            }
        }
        Intent documents = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*");
        documents.addCategory(Intent.CATEGORY_OPENABLE);
        documents.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try {
            startActivityForResult(documents, PICK_IMAGES);
        } catch (ActivityNotFoundException exception) {
            postToast("找不到系统图片选择器");
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQUEST_MEDIA_PERMISSION || grantResults.length == 0) return;
        if (hasGalleryAccess()) {
            openPicker();
        } else {
            openSystemPicker();
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICK_IMAGES || resultCode != RESULT_OK || data == null) return;

        int previousCount = imageUris.size();
        ClipData photos = data.getClipData();
        if (photos != null) {
            for (int index = 0; index < photos.getItemCount(); index++) {
                appendUri(photos.getItemAt(index).getUri());
            }
        }
        appendUri(data.getData());
        if (imageUris.size() != previousCount) {
            refreshPreview();
        }
    }

    private void appendUri(Uri uri) {
        if (uri == null || imageUris.contains(uri)) return;
        imageUris.add(uri);
        try {
            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException ignored) {
            // A temporary read grant also works for the active collage.
        }
    }

    private void clearSelection() {
        for (Uri uri : imageUris) {
            try {
                getContentResolver().releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (SecurityException ignored) {
                // The picker may have provided a temporary read grant only.
            }
        }
        imageUris.clear();
        refreshPreview();
    }

    private void refreshPreview() {
        layoutText.setText(columns + " 列 × 自动行数");
        countText.setText(imageUris.isEmpty() ? "尚未选择图片" : String.format(Locale.CHINA, "已选择 %d 张图片", imageUris.size()));
        updateSelectionActions();
        int generation = ++previewGeneration;
        List<Uri> selection = new ArrayList<>(imageUris);
        int previewColumns = columns;
        preview.setPhotos(new ArrayList<>(), new ArrayList<>(), previewColumns);
        if (selection.isEmpty()) return;
        executor.execute(() -> {
            ArrayList<Bitmap> thumbnails = new ArrayList<>();
            ArrayList<Size> sizes = new ArrayList<>();
            try {
                for (Uri uri : selection) {
                    Size[] originalSize = new Size[1];
                    Bitmap image = ImageDecoder.decodeBitmap(
                            ImageDecoder.createSource(getContentResolver(), uri), (decoder, info, source) -> {
                                originalSize[0] = info.getSize();
                                setDecodeSize(decoder, originalSize[0], 256);
                            });
                    thumbnails.add(image);
                    sizes.add(originalSize[0]);
                }
                runOnUiThread(() -> {
                    if (generation == previewGeneration && !isDestroyed()) {
                        preview.setPhotos(thumbnails, sizes, previewColumns);
                    }
                });
            } catch (IOException | RuntimeException exception) {
                runOnUiThread(() -> {
                    if (generation == previewGeneration) preview.setMessage("部分图片无法读取");
                });
            }
        });
    }

    private void updateSelectionActions() {
        clearButton.setVisibility(imageUris.isEmpty() ? View.GONE : View.VISIBLE);
        clearButton.setEnabled(!exporting);
        exportButton.setEnabled(!imageUris.isEmpty() && !exporting);
        compactExportButton.setEnabled(!imageUris.isEmpty() && !exporting);
    }

    private class CollagePreview extends View {
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        private List<Bitmap> photos = new ArrayList<>();
        private CollageLayout layout;
        private String message = "";

        CollagePreview(Context context) { super(context); }

        void setPhotos(List<Bitmap> photos, List<Size> sizes, int columns) {
            this.photos = photos;
            this.layout = sizes.isEmpty() ? null : new CollageLayout(sizes, columns);
            setMessage(imageUris.isEmpty() ? "选择图片后，这里会显示完整预览" : "正在加载预览…");
        }

        void setMessage(String message) {
            this.message = message;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (layout == null) {
                paint.setColor(Color.rgb(156, 166, 157));
                paint.setTextSize(dp(14));
                paint.setTextAlign(Paint.Align.CENTER);
                canvas.drawText(message, getWidth() / 2f, getHeight() / 2f, paint);
                return;
            }
            int width = Math.max(1, (int) Math.min(getWidth(), getHeight() / layout.heightRatio));
            int height = Math.max(1, (int) Math.round(width * layout.heightRatio));
            canvas.save();
            canvas.translate((getWidth() - width) / 2f, (getHeight() - height) / 2f);
            paint.setColor(Color.WHITE);
            canvas.drawRect(0, 0, width, height, paint);
            for (int index = 0; index < photos.size(); index++) {
                canvas.drawBitmap(photos.get(index), null, layout.cell(index, width, height), paint);
            }
            canvas.restore();
        }
    }

    private static void setDecodeSize(ImageDecoder decoder, Size source, int maxEdge) {
        double scale = Math.min(1, (double) maxEdge / Math.max(source.getWidth(), source.getHeight()));
        decoder.setTargetSize(Math.max(1, (int) Math.round(source.getWidth() * scale)),
                Math.max(1, (int) Math.round(source.getHeight() * scale)));
    }

    private Size readImageSize(Uri uri) throws IOException {
        Size[] original = new Size[1];
        Bitmap sample = ImageDecoder.decodeBitmap(
                ImageDecoder.createSource(getContentResolver(), uri), (decoder, info, source) -> {
                    original[0] = info.getSize();
                    decoder.setTargetSize(1, 1);
                    decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                });
        sample.recycle();
        return original[0];
    }

    private void exportImage(boolean compact) {
        if (imageUris.isEmpty() || exporting) return;
        List<Uri> exportUris = new ArrayList<>(imageUris);
        int exportColumns = columns;
        exporting = true;
        updateSelectionActions();
        progressBar.setVisibility(View.VISIBLE);
        executor.execute(() -> { Bitmap output=null; try {
            ArrayList<Size> sizes = new ArrayList<>();
            for (Uri uri : exportUris) sizes.add(readImageSize(uri));
            int maxEdge = compact ? 6000 : 12000;
            long pixelBudget = Math.min(compact ? 24_000_000L : 48_000_000L,
                    Runtime.getRuntime().maxMemory() / 12);
            CollageLayout layout = new CollageLayout(sizes, exportColumns);
            Size canvasSize = layout.exportSize(maxEdge, pixelBudget);
            int canvasWidth = canvasSize.getWidth(), canvasHeight = canvasSize.getHeight();
            output = Bitmap.createBitmap(canvasWidth, canvasHeight, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(output);
            canvas.drawColor(Color.WHITE);
            Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
            for (int index = 0; index < exportUris.size(); index++) {
                RectF rect = layout.cell(index, canvasWidth, canvasHeight);
                if (rect.isEmpty()) throw new IOException("图片数量或长宽比超出当前画布容量");
                int target = (int) Math.max(rect.width(), rect.height());
                Bitmap photo = ImageDecoder.decodeBitmap(
                        ImageDecoder.createSource(getContentResolver(), exportUris.get(index)),
                        (decoder, info, source) -> {
                            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                            setDecodeSize(decoder, info.getSize(), target);
                        });
                try {
                    canvas.drawBitmap(photo, null, rect, paint);
                } finally {
                    photo.recycle();
                }
            }
            String extension = compact ? ".jpg" : ".png";
            String mimeType = compact ? "image/jpeg" : "image/png";
            Bitmap.CompressFormat format = compact ? Bitmap.CompressFormat.JPEG : Bitmap.CompressFormat.PNG;
            int quality = compact ? 88 : 100;
            ContentValues values=new ContentValues(); values.put(MediaStore.Images.Media.DISPLAY_NAME,"全像拼图_"+System.currentTimeMillis()+extension); values.put(MediaStore.Images.Media.MIME_TYPE,mimeType); values.put(MediaStore.Images.Media.RELATIVE_PATH,Environment.DIRECTORY_PICTURES+"/全像拼图"); Uri saved=getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values); if(saved==null) throw new IOException("无法创建保存文件"); try(OutputStream out=getContentResolver().openOutputStream(saved)){output.compress(format,quality,out);}
            postToast(compact ? "已保存平衡 JPG，到相册 / Pictures / 全像拼图" : "已保存高清 PNG，到相册 / Pictures / 全像拼图");
        } catch(Exception e) { postToast("导出失败："+e.getMessage()); } finally { if(output!=null) output.recycle(); runOnUiThread(()->{progressBar.setVisibility(View.GONE);exporting=false;updateSelectionActions();}); } });
    }
    private void postToast(String message) { runOnUiThread(()->Toast.makeText(this,message,Toast.LENGTH_LONG).show()); }
}
