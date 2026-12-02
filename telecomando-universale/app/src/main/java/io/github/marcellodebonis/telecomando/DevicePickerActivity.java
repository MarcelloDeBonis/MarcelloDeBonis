package io.github.marcellodebonis.telecomando;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Scelta del telecomando: preferiti, categorie, marche, modelli e ricerca per nome. */
public class DevicePickerActivity extends Activity {

    private static final int HEADER = 0;
    private static final int SCAN = 1;
    private static final int CATEGORY = 2;
    private static final int BRAND = 3;
    private static final int DEVICE = 4;
    private static final int SAVED = 5;

    private static final class Row {
        final int kind;
        final String title;
        final String subtitle;
        final Object payload;

        Row(int kind, String title, String subtitle, Object payload) {
            this.kind = kind;
            this.title = title;
            this.subtitle = subtitle;
            this.payload = payload;
        }
    }

    private final List<Row> rows = new ArrayList<>();
    private final RowAdapter adapter = new RowAdapter();
    private IrDatabase db;
    private String category;
    private String brand;
    private String query = "";

    private TextView title;
    private EditText search;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_picker);
        title = findViewById(R.id.pickerTitle);
        search = findViewById(R.id.search);
        ListView list = findViewById(R.id.list);
        list.setAdapter(adapter);

        findViewById(R.id.btnBack).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onBackPressed();
            }
        });
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                query = s.toString().trim();
                rebuild();
            }
        });
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                open(rows.get(position));
            }
        });
        list.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
                Row row = rows.get(position);
                if (row.kind != SAVED) {
                    return false;
                }
                confirmRemove((Device) row.payload);
                return true;
            }
        });

        Db.load(this, new Db.Callback() {
            @Override
            public void onReady(IrDatabase database) {
                db = database;
                if (!isFinishing()) {
                    rebuild();
                }
            }
        });
        rebuild();
    }

    @Override
    public void onBackPressed() {
        if (!query.isEmpty()) {
            search.setText("");
        } else if (brand != null) {
            brand = null;
            rebuild();
        } else if (category != null) {
            category = null;
            rebuild();
        } else {
            finish();
        }
    }

    private void open(Row row) {
        switch (row.kind) {
            case SCAN:
                startActivity(new Intent(this, ScanActivity.class));
                finish();
                break;
            case CATEGORY:
                category = (String) row.payload;
                rebuild();
                break;
            case BRAND:
                brand = (String) row.payload;
                rebuild();
                break;
            case DEVICE:
            case SAVED:
                Prefs.select(this, (Device) row.payload);
                finish();
                break;
            default:
                break;
        }
    }

    private void confirmRemove(final Device device) {
        new AlertDialog.Builder(this)
                .setMessage(getString(R.string.remove_saved, device.title()))
                .setPositiveButton(R.string.remove, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        Prefs.removeSaved(DevicePickerActivity.this, device.id());
                        rebuild();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void rebuild() {
        rows.clear();
        if (db == null) {
            title.setText(R.string.loading);
            adapter.notifyDataSetChanged();
            return;
        }
        if (!query.isEmpty()) {
            title.setText(R.string.picker_results);
            List<Device> found = db.search(query, 300);
            if (found.isEmpty()) {
                rows.add(new Row(HEADER, getString(R.string.no_results), null, null));
            }
            for (Device d : found) {
                rows.add(deviceRow(DEVICE, d, d.title(), d.category));
            }
            rows.add(new Row(SCAN, getString(R.string.not_found_scan),
                    getString(R.string.not_found_scan_sub), null));
        } else if (category == null) {
            title.setText(R.string.menu_choose);
            rows.add(new Row(SCAN, getString(R.string.menu_scan),
                    getString(R.string.scan_row_sub), null));
            List<Row> saved = new ArrayList<>();
            for (String id : Prefs.saved(this)) {
                Device d = db.byId(id);
                if (d != null) {
                    saved.add(deviceRow(SAVED, d, d.title(), d.category));
                }
            }
            if (!saved.isEmpty()) {
                rows.add(new Row(HEADER, getString(R.string.my_devices), null, null));
                rows.addAll(saved);
            }
            rows.add(new Row(HEADER, getString(R.string.categories), null, null));
            for (String c : db.categories()) {
                int brands = db.brands(c).size();
                rows.add(new Row(CATEGORY, c,
                        getResources().getQuantityString(R.plurals.brands, brands, brands), c));
            }
        } else if (brand == null) {
            title.setText(category);
            for (String b : db.brands(category)) {
                int models = db.models(category, b).size();
                rows.add(new Row(BRAND, b,
                        getResources().getQuantityString(R.plurals.models, models, models), b));
            }
        } else {
            title.setText(getString(R.string.picker_brand_title, category, brand));
            for (Device d : db.models(category, brand)) {
                rows.add(deviceRow(DEVICE, d, d.model, null));
            }
        }
        adapter.notifyDataSetChanged();
    }

    private Row deviceRow(int kind, Device d, String rowTitle, String prefix) {
        String keys = getResources().getQuantityString(R.plurals.keys, d.signals.size(),
                d.signals.size());
        return new Row(kind, rowTitle, prefix == null ? keys : prefix + " · " + keys, d);
    }

    private final class RowAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return rows.size();
        }

        @Override
        public Object getItem(int position) {
            return rows.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(int position) {
            return rows.get(position).kind == HEADER ? 0 : 1;
        }

        @Override
        public boolean areAllItemsEnabled() {
            return false;
        }

        @Override
        public boolean isEnabled(int position) {
            return rows.get(position).kind != HEADER;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            Row row = rows.get(position);
            View view = convertView;
            if (view == null) {
                view = LayoutInflater.from(DevicePickerActivity.this).inflate(
                        row.kind == HEADER ? R.layout.row_header : R.layout.row_item, parent, false);
            }
            if (row.kind == HEADER) {
                ((TextView) view).setText(row.title);
                return view;
            }
            TextView rowTitle = view.findViewById(R.id.rowTitle);
            TextView rowSubtitle = view.findViewById(R.id.rowSubtitle);
            rowTitle.setText(row.title);
            rowTitle.setTextColor(getResources().getColor(
                    row.kind == SCAN ? R.color.accent : R.color.text));
            rowSubtitle.setText(row.subtitle);
            rowSubtitle.setVisibility(row.subtitle == null ? View.GONE : View.VISIBLE);
            return view;
        }
    }
}
