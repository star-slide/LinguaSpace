package io.linguaspace.sample;

import android.app.*;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.view.*;
import android.widget.*;

public class Demo extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(pad, pad * 3, pad, pad * 2);
        TextView title = new TextView(this);
        title.setText(getString(R.string.title));
        title.setTextSize(24);
        column.addView(title);
        TextView label = new TextView(this);
        label.setText("Welcome");
        label.setTextSize(22);
        column.addView(label);
        Button settings = new Button(this);
        settings.setText("Settings");
        settings.setOnClickListener(v -> {
            if (!"Settings".contentEquals(settings.getText())) {
                label.setText("FAIL: source changed");
                return;
            }
            int count = getPreferences(0).getInt("clicks", 0) + 1;
            getPreferences(0).edit().putInt("clicks", count).apply();
            label.setText((count % 2 == 1) ? "Saved" : "Welcome");
            title.setText(getString(R.string.title) + " · " + count);
        });
        column.addView(settings);
        CheckBox check = new CheckBox(this);
        check.setText("通知");
        column.addView(check);
        Button next = new Button(this);
        next.setText("다음");
        next.setOnClickListener(v -> startActivity(new Intent(this, Details.class)));
        column.addView(next);
        Button dialog = new Button(this);
        dialog.setText("ヘルプ");
        dialog.setOnClickListener(v -> new AlertDialog.Builder(this)
            .setTitle("Help").setMessage("Try again").setPositiveButton("OK", null).show());
        column.addView(dialog);
        Button secure = new Button(this);
        secure.setText("Privacy");
        secure.setOnClickListener(v -> startActivity(new Intent(this, Details.class).putExtra("sensitive", true)));
        column.addView(secure);
        ListView list = new ListView(this);
        String[] items = new String[120];
        String[] labels = {"Home", "検索", "저장", "Cancel", "Refresh", "Account"};
        for (int i = 0; i < items.length; i++) items[i] = labels[i % labels.length];
        list.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, items));
        column.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(column);
    }
}
