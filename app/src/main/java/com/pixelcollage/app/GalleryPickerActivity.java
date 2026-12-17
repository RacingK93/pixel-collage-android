package com.pixelcollage.app;

import android.content.ClipData;
import android.content.ContentUris;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.util.LruCache;
import android.util.Size;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public class GalleryPickerActivity extends android.app.Activity {
    private static final String STATE_SELECTION = "selectedUris";
    private final ArrayList<Uri> imageUris = new ArrayList<>();
    private final LinkedHashSet<Uri> selectedUris = new LinkedHashSet<>();
    private final Map<Uri, CellHolder> cells = new HashMap<>();
    private final ExecutorService thumbnailExecutor = Executors.newFixedThreadPool(3);
    private final LruCache<Uri, Bitmap> thumbnailCache = new LruCache<>(8 * 1024 * 1024) {
        @Override protected int sizeOf(Uri uri, Bitmap bitmap) { return bitmap.getAllocationByteCount(); }
    };
    private LinearLayout galleryRows;
    private TextView selectedText;
    private Button addButton;
    private ProgressBar loading;
    private TextView emptyText;

    private int dp(float value) { return (int) (value * getResources().getDisplayMetrics().density + 0.5f); }

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            ArrayList<String> saved = savedInstanceState.getStringArrayList(STATE_SELECTION);
            if (saved != null) for (String uri : saved) selectedUris.add(Uri.parse(uri));
        }
        buildUi(); updateSelection(); loadImages();
    }

    @Override protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState); ArrayList<String> saved = new ArrayList<>();
        for (Uri uri : selectedUris) saved.add(uri.toString()); outState.putStringArrayList(STATE_SELECTION, saved);
    }

    private TextView text(String value, float size, int color) {
        TextView view = new TextView(this); view.setText(value); view.setTextSize(size); view.setTextColor(color); return view;
    }

    private Button actionButton(String value, boolean accent) {
        Button button = new Button(this); button.setText(value); button.setTextSize(14); button.setAllCaps(false);
        button.setTextColor(accent ? Color.rgb(36, 48, 30) : Color.rgb(233, 238, 231));
        button.setBackgroundResource(accent ? R.drawable.rounded_button : R.drawable.rounded_button_dark); return button;
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(Color.rgb(20, 23, 22));
        LinearLayout toolbar = new LinearLayout(this); toolbar.setGravity(Gravity.CENTER_VERTICAL); toolbar.setPadding(dp(16), dp(10), dp(16), dp(8));
        Button cancel = actionButton("取消", false); cancel.setOnClickListener(v -> finish()); toolbar.addView(cancel, new LinearLayout.LayoutParams(dp(74), dp(44)));
        TextView title = text("选择图片", 20, Color.rgb(233, 238, 231)); title.setGravity(Gravity.CENTER); toolbar.addView(title, new LinearLayout.LayoutParams(0, dp(44), 1));
        selectedText = text("已选择 0 张", 14, Color.rgb(156, 166, 157)); selectedText.setGravity(Gravity.CENTER); toolbar.addView(selectedText, new LinearLayout.LayoutParams(dp(100), dp(44))); root.addView(toolbar);
        String hintText = MainActivity.hasLimitedGalleryAccess(this) ? "仅显示已授权的照片，可连续勾选" : "轻点勾选或取消，按勾选顺序添加";
        TextView hint = text(hintText, 13, Color.rgb(156, 166, 157)); hint.setPadding(dp(18), 0, dp(18), dp(10)); root.addView(hint, new LinearLayout.LayoutParams(-1, -2));
        FrameLayout content = new FrameLayout(this); ScrollView scroll = new ScrollView(this); galleryRows = new LinearLayout(this); galleryRows.setOrientation(LinearLayout.VERTICAL); galleryRows.setPadding(dp(8), 0, dp(8), 0); scroll.addView(galleryRows, new ScrollView.LayoutParams(-1, -2)); content.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        loading = new ProgressBar(this); content.addView(loading, new FrameLayout.LayoutParams(dp(42), dp(42), Gravity.CENTER)); emptyText = text("", 14, Color.rgb(156, 166, 157)); emptyText.setGravity(Gravity.CENTER); emptyText.setVisibility(View.GONE); content.addView(emptyText, new FrameLayout.LayoutParams(-1, -1)); root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout footer = new LinearLayout(this); footer.setPadding(dp(16), dp(8), dp(16), dp(14)); addButton = actionButton("添加到拼图", true); addButton.setEnabled(false); addButton.setOnClickListener(v -> returnSelection()); footer.addView(addButton, new LinearLayout.LayoutParams(-1, dp(52))); root.addView(footer); setContentView(root);
    }

    private void loadImages() {
        thumbnailExecutor.execute(() -> {
            ArrayList<Uri> loaded = new ArrayList<>(); String error = "相册中没有可选的图片"; Uri collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL);
            try (Cursor cursor = getContentResolver().query(collection, new String[]{MediaStore.Images.Media._ID}, null, null, MediaStore.Images.Media.DATE_ADDED + " DESC, " + MediaStore.Images.Media._ID + " DESC")) {
                if (cursor != null) { int idColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID); while (cursor.moveToNext()) loaded.add(ContentUris.withAppendedId(collection, cursor.getLong(idColumn))); } else error = "无法读取相册";
            } catch (RuntimeException exception) { error = "无法读取相册，请检查照片访问权限"; }
            String emptyMessage = error; runOnUiThread(() -> { if (isDestroyed() || isFinishing()) return; imageUris.clear(); imageUris.addAll(loaded); selectedUris.retainAll(new java.util.HashSet<>(loaded)); renderGallery(); updateSelection(); loading.setVisibility(View.GONE); if (loaded.isEmpty()) { emptyText.setText(emptyMessage); emptyText.setVisibility(View.VISIBLE); } });
        });
    }

    private void renderGallery() {
        galleryRows.removeAllViews(); cells.clear(); int cellSize = Math.max(dp(72), (getResources().getDisplayMetrics().widthPixels - dp(40)) / 4);
        for (int start = 0; start < imageUris.size(); start += 4) {
            LinearLayout row = new LinearLayout(this); row.setGravity(Gravity.CENTER_VERTICAL);
            for (int offset = 0; offset < 4 && start + offset < imageUris.size(); offset++) {
                int index = start + offset; Uri uri = imageUris.get(index); FrameLayout cell = new FrameLayout(this); cell.setPadding(dp(3), dp(3), dp(3), dp(3));
                ImageView image = new ImageView(this); image.setScaleType(ImageView.ScaleType.CENTER_CROP); cell.addView(image, new FrameLayout.LayoutParams(-1, -1));
                TextView badge = text("", 13, Color.WHITE); badge.setGravity(Gravity.CENTER); FrameLayout.LayoutParams badgeParams = new FrameLayout.LayoutParams(dp(25), dp(25), Gravity.TOP | Gravity.END); badgeParams.topMargin = dp(4); badgeParams.setMarginEnd(dp(4)); cell.addView(badge, badgeParams);
                CellHolder holder = new CellHolder(cell, image, badge); cells.put(uri, holder); cell.setContentDescription("第 " + (index + 1) + " 张图片"); cell.setOnClickListener(v -> toggleSelection(uri)); row.addView(cell, new LinearLayout.LayoutParams(0, cellSize, 1)); bindThumbnail(holder, uri, cellSize);
            }
            galleryRows.addView(row, new LinearLayout.LayoutParams(-1, cellSize));
        }
        updateSelectionStyles();
    }

    private void bindThumbnail(CellHolder holder, Uri uri, int cellSize) {
        holder.image.setTag(uri); Bitmap cached = thumbnailCache.get(uri); holder.image.setImageBitmap(cached); if (cached != null) return;
        holder.thumbnailTask = thumbnailExecutor.submit(() -> { try { Bitmap thumbnail = getContentResolver().loadThumbnail(uri, new Size(cellSize, cellSize), null); thumbnailCache.put(uri, thumbnail); runOnUiThread(() -> { if (!isDestroyed() && uri.equals(holder.image.getTag())) holder.image.setImageBitmap(thumbnail); }); } catch (IOException | RuntimeException ignored) {} });
    }

    private void toggleSelection(Uri uri) { if (!selectedUris.add(uri)) selectedUris.remove(uri); updateSelection(); }

    private void updateSelection() { selectedText.setText("已选择 " + selectedUris.size() + " 张"); addButton.setEnabled(!selectedUris.isEmpty()); updateSelectionStyles(); }

    private void updateSelectionStyles() {
        int order = 1; for (Uri uri : selectedUris) { CellHolder holder = cells.get(uri); if (holder != null) { holder.cell.setBackground(selectionBackground(true)); holder.cell.setContentDescription("已选择第 " + order + " 张图片"); holder.badge.setText("✓"); holder.badge.setBackground(circleBackground(true)); holder.badge.setTextColor(Color.rgb(36, 48, 30)); } order++; }
        for (Map.Entry<Uri, CellHolder> entry : cells.entrySet()) if (!selectedUris.contains(entry.getKey())) { CellHolder holder = entry.getValue(); holder.cell.setBackground(selectionBackground(false)); holder.cell.setContentDescription("图片"); holder.badge.setText(""); holder.badge.setBackground(circleBackground(false)); }
    }

    private void returnSelection() { if (selectedUris.isEmpty()) return; java.util.Iterator<Uri> iterator = selectedUris.iterator(); Intent result = new Intent(); ClipData data = ClipData.newRawUri("images", iterator.next()); while (iterator.hasNext()) data.addItem(new ClipData.Item(iterator.next())); result.setClipData(data); setResult(RESULT_OK, result); finish(); }

    @Override protected void onDestroy() { thumbnailExecutor.shutdownNow(); super.onDestroy(); }

    private static class CellHolder { final FrameLayout cell; final ImageView image; final TextView badge; Future<?> thumbnailTask; CellHolder(FrameLayout cell, ImageView image, TextView badge) { this.cell = cell; this.image = image; this.badge = badge; } }

    private GradientDrawable selectionBackground(boolean selected) { GradientDrawable drawable = new GradientDrawable(); drawable.setCornerRadius(dp(7)); drawable.setColor(selected ? Color.rgb(74, 92, 61) : Color.rgb(37, 44, 39)); drawable.setStroke(dp(selected ? 3 : 1), selected ? Color.rgb(216, 250, 131) : Color.rgb(61, 73, 65)); return drawable; }
    private GradientDrawable circleBackground(boolean selected) { GradientDrawable drawable = new GradientDrawable(); drawable.setShape(GradientDrawable.OVAL); drawable.setColor(selected ? Color.rgb(216, 250, 131) : 0x99000000); if (!selected) drawable.setStroke(dp(2), 0xFFF0F0F0); return drawable; }
}
