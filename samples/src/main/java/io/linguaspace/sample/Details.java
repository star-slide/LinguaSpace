package io.linguaspace.sample;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.*;

public class Details extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout column = new LinearLayout(this);
        column.setGravity(Gravity.CENTER);
        column.setOrientation(LinearLayout.VERTICAL);
        TextView text = new TextView(this);
        text.setText("Network settings");
        text.setTextSize(24);
        column.addView(text);
        Button back = new Button(this);
        back.setText("戻る");
        back.setOnClickListener(v -> finish());
        column.addView(back);
        if (getIntent().getBooleanExtra("sensitive", false)) {
            EditText password = new EditText(this);
            password.setHint("Password");
            password.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
            column.addView(password);
        }
        setContentView(column);
    }
}
