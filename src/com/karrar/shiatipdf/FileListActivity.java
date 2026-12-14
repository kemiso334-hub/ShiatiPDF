package com.karrar.shiatipdf;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.AsyncTask;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.OpenableColumns;
import android.os.ParcelFileDescriptor;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.ArrayAdapter;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.Map;

public class FileListActivity extends Activity {

    private android.graphics.drawable.GradientDrawable cardBg() {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setCornerRadius(14 * getResources().getDisplayMetrics().density);
        g.setColor(android.graphics.Color.WHITE);
        g.setStroke((int) (getResources().getDisplayMetrics().density), 0xFFD8EADD);
        return g;
    }

    private List<File> allFiles = new ArrayList<>();
    private List<File> shownFiles = new ArrayList<>();
    private GridView gridView;
    private BookAdapter bookAdapter;
    private TextView headerView;
    private EditText searchBox;
    private Spinner sortSpinner;

    private static final String[][] SORT_OPTIONS = {
        {"بالاسم (أ-ي)", "name_asc"},
        {"بالاسم (ي-أ)", "name_desc"},
        {"الأحدث", "date_desc"},
        {"الأقدم", "date_asc"},
        {"الأكبر حجماً", "size_desc"},
        {"الأصغر حجماً", "size_asc"},
    };

    private int currentSort = 0;

    // Thumbnail cache: path -> bitmap
    private Map<String, Bitmap> thumbCache = new java.util.LinkedHashMap<String, Bitmap>() {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Bitmap> eldest) {
            // Cap cached cover thumbnails so a huge library cannot grow
            // memory without bound while scrolling.
            return size() > 120;
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#F3F8F4"));
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public android.view.WindowInsets onApplyWindowInsets(View v, android.view.WindowInsets insets) {
                int top = 0;
                try {
                    top = insets.getInsets(android.view.WindowInsets.Type.statusBars()).top;
                } catch (Exception e) {
                    int resId = getResources().getIdentifier("status_bar_height", "dimen", "android");
                    if (resId > 0) top = getResources().getDimensionPixelSize(resId);
                }
                v.setPadding(0, top, 0, 0);
                return insets;
            }
        });

        // Header bar
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackgroundColor(Color.parseColor("#0B6B44"));
        header.setPadding(20, 16, 20, 12);

        headerView = new TextView(this);
        headerView.setText("📚 شيعتي PDF");
        headerView.setTextSize(21);
        headerView.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        headerView.setTextColor(Color.WHITE);
        header.addView(headerView);

        // Search + sort row
        LinearLayout searchRow = new LinearLayout(this);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.setMargins(0, 12, 0, 0);
        searchRow.setLayoutParams(rowLp);

        searchBox = new EditText(this);
        searchBox.setHint("🔍 ابحث عن كتاب...");
        searchBox.setTextColor(Color.WHITE);
        searchBox.setHintTextColor(Color.parseColor("#BFE3CF"));
        searchBox.setBackgroundColor(Color.parseColor("#0E5B38"));
        searchBox.setPadding(20, 12, 20, 12);
        searchBox.setSingleLine(true);
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        searchLp.setMargins(0, 0, 12, 0);
        searchBox.setLayoutParams(searchLp);
        searchRow.addView(searchBox);

        sortSpinner = new Spinner(this);
        ArrayAdapter<CharSequence> spinAdapter = new ArrayAdapter<>(this,
            android.R.layout.simple_spinner_item);
        for (String[] opt : SORT_OPTIONS) spinAdapter.add(opt[0]);
        spinAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        sortSpinner.setAdapter(spinAdapter);
        sortSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                currentSort = pos;
                applyFilterAndSort();
            }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });
        searchRow.addView(sortSpinner);

        header.addView(searchRow);

        Button pickBtn = new Button(this);
        pickBtn.setText("📂 اختر PDF من الهاتف");
        pickBtn.setTextSize(14);
        LinearLayout.LayoutParams pickLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pickLp.setMargins(0, 12, 0, 0);
        pickBtn.setLayoutParams(pickLp);
        pickBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openFilePicker(); }
        });
        header.addView(pickBtn);
        root.addView(header);

        searchBox.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { applyFilterAndSort(); }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
        });

        gridView = new GridView(this);
        gridView.setNumColumns(2);
        gridView.setColumnWidth(170);
        gridView.setVerticalSpacing(14);
        gridView.setHorizontalSpacing(14);
        gridView.setPadding(14, 14, 14, 14);
        gridView.setClipToPadding(false);
        gridView.setCacheColorHint(Color.parseColor("#F3F8F4"));
        gridView.setSmoothScrollbarEnabled(true);
        bookAdapter = new BookAdapter();
        gridView.setAdapter(bookAdapter);
        gridView.setLayoutParams(new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(gridView);

        gridView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> parent, View view, int pos, long id) {
                File f = shownFiles.get(pos);
                Intent intent = new Intent(FileListActivity.this, PdfViewerActivity.class);
                intent.putExtra("pdf_path", f.getAbsolutePath());
                intent.putExtra("pdf_name", f.getName());
                startActivity(intent);
            }
        });

        setContentView(root);

        if (Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager()) {
            showPermissionRequest(root);
        } else {
            loadPdfFiles();
        }
    }

    private void showPermissionRequest(LinearLayout root) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(48, 48, 48, 48);

        TextView msg = new TextView(this);
        msg.setText("يحتاج التطبيق إذن الوصول إلى الملفات\nلعرض كتب PDF من مجلد «كتبي».\n\nاضغط الزر التالي وفعّل «السماح بإدارة جميع الملفات» ثم عد إلى التطبيق.");
        msg.setTextSize(16);
        msg.setGravity(Gravity.CENTER);
        box.addView(msg);

        Button btn = new Button(this);
        btn.setText("منح إذن الملفات");
        btn.setPadding(32, 16, 32, 16);
        btn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                intent.setData(Uri.parse("package:" + getPackageName()));
                startActivity(intent);
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 32, 0, 0);
        btn.setLayoutParams(lp);
        box.addView(btn);

        root.addView(box);
        headerView.setText("📚 شيعتي PDF — إذن مطلوب");
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()) {
            if (allFiles.isEmpty()) loadPdfFiles();
        }
    }

    private void loadPdfFiles() {
        // Background scan of the phone's document folders: never block the UI.
        new Thread(new Runnable() {
            @Override public void run() {
                final List<File> found = new ArrayList<>();
                scanPhoneDocuments(found);
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        allFiles.clear();
                        allFiles.addAll(found);
                        applyFilterAndSort();
                    }
                });
            }
        }).start();
    }

    private void scanPhoneDocuments(List<File> out) {
        File root = Environment.getExternalStorageDirectory();
        Set<String> seenFiles = new HashSet<>();
        Set<String> seenDirs = new HashSet<>();
        scanDir(root, 0, out, seenFiles, seenDirs);
    }

    private void scanDir(File dir, int depth, List<File> out,
                         Set<String> seenFiles, Set<String> seenDirs) {
        if (dir == null || depth > 8) return;
        String canon;
        try { canon = dir.getCanonicalPath(); } catch (Exception e) { canon = dir.getAbsolutePath(); }
        if (!seenDirs.add(canon)) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            String name = f.getName();
            if (f.isDirectory()) {
                if (depth == 0 && isSkippedTopDir(name)) continue;
                if (name.startsWith(".")) continue;
                scanDir(f, depth + 1, out, seenFiles, seenDirs);
            } else if (isPdfFile(f) && seenFiles.add(f.getAbsolutePath())) {
                out.add(f);
            }
        }
    }

    private static boolean isSkippedTopDir(String name) {
        return name.equals("Android") || name.equals("DCIM") || name.equals("Pictures")
            || name.equals("Music") || name.equals("Movies") || name.equals("Podcasts")
            || name.equals("Ringtones") || name.equals("Alarms") || name.equals("Notifications")
            || name.equals("Sounds") || name.equals("Audiobooks") || name.equals("magazine")
            || name.equals("pictorial") || name.equals("parallel_intl") || name.equals("storage");
    }

    private static boolean isPdfFile(File f) {
        return f.getName().toLowerCase().endsWith(".pdf");
    }

    private void openFilePicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/pdf"});
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try { startActivityForResult(intent, 2001); } catch (Exception e) {
            Toast.makeText(this, "لا يوجد تطبيق لاختيار الملفات", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != 2001 || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        try {
            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception ignored) {}
        String name = queryDisplayName(uri);
        if (name == null) name = uri.getLastPathSegment();
        Intent viewer = new Intent(this, PdfViewerActivity.class);
        viewer.putExtra("pdf_path", uri.toString());
        viewer.putExtra("pdf_name", name);
        startActivity(viewer);
    }

    private String queryDisplayName(Uri uri) {
        Cursor c = null;
        try {
            c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) return c.getString(idx);
            }
        } catch (Exception ignored) {}
        try { if (c != null) c.close(); } catch (Exception ignored) {}
        return null;
    }

    private void applyFilterAndSort() {
        String q = searchBox != null ? searchBox.getText().toString().trim().toLowerCase() : "";
        shownFiles.clear();
        for (File f : allFiles) {
            if (q.isEmpty() || f.getName().toLowerCase().contains(q)
                || f.getParentFile().getName().toLowerCase().contains(q)) {
                shownFiles.add(f);
            }
        }
        String mode = SORT_OPTIONS[currentSort][1];
        Collections.sort(shownFiles, new Comparator<File>() {
            @Override public int compare(File a, File b) {
                switch (mode) {
                    case "name_asc": return a.getName().compareToIgnoreCase(b.getName());
                    case "name_desc": return b.getName().compareToIgnoreCase(a.getName());
                    case "date_desc": return Long.compare(b.lastModified(), a.lastModified());
                    case "date_asc": return Long.compare(a.lastModified(), b.lastModified());
                    case "size_desc": return Long.compare(b.length(), a.length());
                    case "size_asc": return Long.compare(a.length(), b.length());
                    default: return 0;
                }
            }
        });
        if (gridView != null) {
            // Reuse one adapter: filtering/sorting no longer recreates the
            // grid (which reset scroll position and re-bound every card).
            if (bookAdapter == null) {
                bookAdapter = new BookAdapter();
                gridView.setAdapter(bookAdapter);
            } else {
                bookAdapter.notifyDataSetChanged();
            }
        }
        if (headerView != null) {
            headerView.setText("📚 مكتبتي — " + shownFiles.size() + " كتاب");
        }
    }

    // Generate thumbnail from first page of PDF
    private Bitmap makeThumbnail(File f) {
        String key = f.getAbsolutePath();
        Bitmap cached = thumbCache.get(key);
        if (cached != null) return cached;
        ParcelFileDescriptor pfd = null;
        PdfRenderer renderer = null;
        PdfRenderer.Page page = null;
        try {
            pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
            renderer = new PdfRenderer(pfd);
            if (renderer.getPageCount() == 0) return null;
            page = renderer.openPage(0);
            int w = page.getWidth(), h = page.getHeight();
            int tw = 360;
            int th = Math.max(1, (int) (tw * ((float) h / Math.max(1, w))));
            Bitmap bmp = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888);
            bmp.eraseColor(Color.WHITE);
            android.graphics.Matrix m = new android.graphics.Matrix();
            m.postScale((float) tw / w, (float) th / h);
            page.render(bmp, null, m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            thumbCache.put(key, bmp);
            return bmp;
        } catch (Exception e) {
            return null;
        } finally {
            try { if (page != null) page.close(); } catch (Exception ignored) {}
            try { if (renderer != null) renderer.close(); } catch (Exception ignored) {}
            try { if (pfd != null) pfd.close(); } catch (Exception ignored) {}
        }
    }

    private class BookAdapter extends BaseAdapter {
        @Override public int getCount() { return shownFiles.size(); }
        @Override public Object getItem(int pos) { return shownFiles.get(pos); }
        @Override public long getItemId(int pos) { return pos; }

        @Override
        public View getView(int pos, View convertView, ViewGroup parent) {
            LinearLayout card;
            ImageView thumb;
            TextView title;
            TextView sub;
            if (convertView == null) {
                card = new LinearLayout(FileListActivity.this);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setBackground(cardBg());
                card.setPadding(10, 10, 10, 12);

                thumb = new ImageView(FileListActivity.this);
                thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
                thumb.setBackgroundColor(Color.parseColor("#EAF5EF"));
                LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 220);
                thumb.setLayoutParams(tp);
                card.addView(thumb);

                title = new TextView(FileListActivity.this);
                title.setTextSize(13);
                title.setMaxLines(2);
                title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                title.setTextColor(Color.parseColor("#14231B"));
                title.setPadding(4, 10, 4, 0);
                card.addView(title);

                sub = new TextView(FileListActivity.this);
                sub.setTextSize(11);
                sub.setTextColor(Color.parseColor("#64796B"));
                sub.setPadding(4, 4, 4, 0);
                card.addView(sub);
                card.setTag(new ViewHolder(thumb, title, sub));
            } else {
                card = (LinearLayout) convertView;
            }
            ViewHolder vh = (ViewHolder) card.getTag();
            File f = shownFiles.get(pos);
            vh.title.setText(f.getName().replace(".pdf", ""));
            long kb = f.length() / 1024;
            String sz = kb > 1024 ? (kb / 1024) + " MB" : kb + " KB";
            vh.sub.setText(f.getParentFile().getName() + " • " + sz);
            vh.thumb.setImageBitmap(null);
            vh.thumb.setTag(f.getAbsolutePath());

            Bitmap cached = thumbCache.get(f.getAbsolutePath());
            if (cached != null) {
                vh.thumb.setImageBitmap(cached);
            } else {
                vh.thumb.setImageResource(android.R.drawable.ic_menu_gallery);
                new ThumbTask(vh.thumb, f).execute();
            }
            return card;
        }
    }

    private static class ViewHolder {
        ImageView thumb; TextView title; TextView sub;
        ViewHolder(ImageView t, TextView ti, TextView s) { thumb = t; title = ti; sub = s; }
    }

    private class ThumbTask extends AsyncTask<Void, Void, Bitmap> {
        private final ImageView iv;
        private final File file;
        ThumbTask(ImageView iv, File f) { this.iv = iv; this.file = f; }
        @Override protected Bitmap doInBackground(Void... params) {
            return makeThumbnail(file);
        }
        @Override protected void onPostExecute(Bitmap bmp) {
            if (bmp != null) {
                Object tag = iv.getTag();
                if (tag != null && tag.equals(file.getAbsolutePath())) {
                    iv.setImageBitmap(bmp);
                }
            }
        }
    }
}
