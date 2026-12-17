package com.pixelcollage.app;

import android.Manifest;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.ImageDecoder;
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
import android.widget.ImageView;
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
    private LinearLayout previewGrid;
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
        previewGrid = new LinearLayout(this); previewGrid.setOrientation(LinearLayout.VERTICAL); previewGrid.setPadding(dp(10), dp(10), dp(10), dp(10)); previewGrid.setBackgroundResource(R.drawable.rounded_panel);
        root.addView(previewGrid, new LinearLayout.LayoutParams(-1, dp(265)));

        root.addView(sectionTitle("宫格布局"));
        LinearLayout layoutRow = new LinearLayout(this); layoutRow.setGravity(Gravity.CENTER_VERTICAL);
        layoutText = label("2 列 × 自动行数", 14, Color.rgb(233,238,231)); layoutRow.addView(layoutText, new LinearLayout.LayoutParams(0, dp(48), 1));
        Button minus = smallButton("−"); Button plus = smallButton("＋");
        minus.setOnClickListener(v -> { if (columns > 1) { columns--; refreshPreview(); } });
        plus.setOnClickListener(v -> { if (columns < 6) { columns++; refreshPreview(); } });
        layoutRow.addView(minus, size(dp(46), dp(46))); addGap(layoutRow, dp(8)); layoutRow.addView(plus, size(dp(46), dp(46))); root.addView(layoutRow);
        TextView hint = label("每张图完整显示，保持原始比例；留白区域不会裁剪内容。", 12, Color.rgb(156,166,157)); root.addView(hint);

        root.addView(sectionTitle("导出"));
        exportButton = button("导出高清 PNG", true); exportButton.setEnabled(false); exportButton.setOnClickListener(v -> exportImage(false)); root.addView(exportButton, fullWidth(dp(52)));
        compactExportButton = button("导出平衡 JPG（更小）", false); compactExportButton.setEnabled(false); compactExportButton.setOnClickListener(v -> exportImage(true)); root.addView(compactExportButton, fullWidth(dp(52)));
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

    private void showEmptyPreview() {
        previewGrid.removeAllViews(); TextView empty=label("选择图片后，这里会显示完整预览", 14, Color.rgb(156,166,157)); empty.setGravity(Gravity.CENTER); previewGrid.addView(empty, new LinearLayout.LayoutParams(-1,-1));
    }

    private void refreshPreview() {
        layoutText.setText(columns + " 列 × 自动行数");
        countText.setText(imageUris.isEmpty() ? "尚未选择图片" : String.format(Locale.CHINA, "已选择 %d 张图片", imageUris.size()));
        updateSelectionActions();
        if (imageUris.isEmpty()) { showEmptyPreview(); return; }
        previewGrid.removeAllViews(); int rows=(imageUris.size()+columns-1)/columns;
        for (int row=0;row<rows;row++) { LinearLayout line=new LinearLayout(this); line.setWeightSum(columns); line.setPadding(0,dp(3),0,dp(3));
            for (int col=0;col<columns;col++) { int index=row*columns+col; FrameCell cell=new FrameCell(this); line.addView(cell,new LinearLayout.LayoutParams(0,-1,1)); if(index<imageUris.size()) cell.load(imageUris.get(index)); }
            previewGrid.addView(line,new LinearLayout.LayoutParams(-1,0,1)); }
    }

    private void updateSelectionActions() {
        clearButton.setVisibility(imageUris.isEmpty() ? View.GONE : View.VISIBLE);
        clearButton.setEnabled(!exporting);
        exportButton.setEnabled(!imageUris.isEmpty() && !exporting);
        compactExportButton.setEnabled(!imageUris.isEmpty() && !exporting);
    }

    private class FrameCell extends ImageView {
        FrameCell(Context c) { super(c); setScaleType(ImageView.ScaleType.FIT_CENTER); setBackgroundResource(R.drawable.slot_background); setPadding(dp(4),dp(4),dp(4),dp(4)); }
        void load(Uri uri) {
            int previewSize = Math.max(dp(48), Math.min(dp(256), dp(380) / columns));
            executor.execute(() -> {
                try {
                    if (!isAttachedToWindow() && isDestroyed()) return;
                    ImageDecoder.Source source = ImageDecoder.createSource(getContentResolver(), uri);
                    Bitmap bitmap = ImageDecoder.decodeBitmap(source, (decoder, info, input) -> {
                        Size size = info.getSize();
                        double scale = Math.min(1.0, (double) previewSize / Math.max(size.getWidth(), size.getHeight()));
                        decoder.setTargetSize(Math.max(1, (int) (size.getWidth() * scale)),
                                Math.max(1, (int) (size.getHeight() * scale)));
                    });
                    runOnUiThread(() -> {
                        if (isAttachedToWindow()) setImageBitmap(bitmap);
                    });
                } catch (IOException | SecurityException exception) {
                    runOnUiThread(() -> {
                        if (isAttachedToWindow()) setContentDescription("图片无法读取");
                    });
                }
            });
        }
    }

    private Bitmap decodeFull(Uri uri) throws IOException {
        ImageDecoder.Source source = ImageDecoder.createSource(getContentResolver(), uri);
        // ImageDecoder applies the photo's orientation before the grid is measured.
        return ImageDecoder.decodeBitmap(source, (decoder, info, input) ->
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE));
    }

    private void exportImage(boolean compact) {
        if (imageUris.isEmpty() || exporting) return;
        List<Uri> exportUris = new ArrayList<>(imageUris);
        int exportColumns = columns;
        exporting = true;
        updateSelectionActions();
        progressBar.setVisibility(View.VISIBLE);
        executor.execute(() -> { Bitmap output=null; ArrayList<Bitmap> bitmaps=new ArrayList<>(); try {
            int maxW=0,maxH=0;
            for (Uri uri : exportUris) {
                Bitmap photo = decodeFull(uri);
                bitmaps.add(photo);
                maxW = Math.max(maxW, photo.getWidth());
                maxH = Math.max(maxH, photo.getHeight());
            }
            int rows=(bitmaps.size()+exportColumns-1)/exportColumns; long totalW=(long)exportColumns*maxW, totalH=(long)rows*maxH;
            int maxEdge = compact ? 6000 : 12000;
            if(totalW>maxEdge || totalH>maxEdge) { float scale=Math.min((float)maxEdge/totalW,(float)maxEdge/totalH); maxW=Math.max(1,(int)(maxW*scale)); maxH=Math.max(1,(int)(maxH*scale)); totalW=(long)exportColumns*maxW; totalH=(long)rows*maxH; }
            output=Bitmap.createBitmap((int)totalW,(int)totalH,Bitmap.Config.ARGB_8888); android.graphics.Canvas canvas=new android.graphics.Canvas(output); canvas.drawColor(Color.WHITE);
            android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG|android.graphics.Paint.FILTER_BITMAP_FLAG); for(int i=0;i<bitmaps.size();i++){Bitmap b=bitmaps.get(i);int left=(i%exportColumns)*maxW,top=(i/exportColumns)*maxH; float scale=Math.min((float)maxW/b.getWidth(),(float)maxH/b.getHeight());float w=b.getWidth()*scale,h=b.getHeight()*scale;float x=left+(maxW-w)/2f,y=top+(maxH-h)/2f;canvas.drawBitmap(b,null,new RectF(x,y,x+w,y+h),paint);}
            String extension = compact ? ".jpg" : ".png";
            String mimeType = compact ? "image/jpeg" : "image/png";
            Bitmap.CompressFormat format = compact ? Bitmap.CompressFormat.JPEG : Bitmap.CompressFormat.PNG;
            int quality = compact ? 88 : 100;
            ContentValues values=new ContentValues(); values.put(MediaStore.Images.Media.DISPLAY_NAME,"全像拼图_"+System.currentTimeMillis()+extension); values.put(MediaStore.Images.Media.MIME_TYPE,mimeType); values.put(MediaStore.Images.Media.RELATIVE_PATH,Environment.DIRECTORY_PICTURES+"/全像拼图"); Uri saved=getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values); if(saved==null) throw new IOException("无法创建保存文件"); try(OutputStream out=getContentResolver().openOutputStream(saved)){output.compress(format,quality,out);}
            postToast(compact ? "已保存平衡 JPG，到相册 / Pictures / 全像拼图" : "已保存高清 PNG，到相册 / Pictures / 全像拼图");
        } catch(Exception e) { postToast("导出失败："+e.getMessage()); } finally { if(output!=null) output.recycle(); for(Bitmap bitmap:bitmaps) if(bitmap!=null&&!bitmap.isRecycled()) bitmap.recycle(); runOnUiThread(()->{progressBar.setVisibility(View.GONE);exporting=false;updateSelectionActions();}); } });
    }
    private void postToast(String message) { runOnUiThread(()->Toast.makeText(this,message,Toast.LENGTH_LONG).show()); }
}
