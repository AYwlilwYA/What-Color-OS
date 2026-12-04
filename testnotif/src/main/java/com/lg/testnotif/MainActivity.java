package com.lg.testnotif;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (getIntent() != null && getIntent().getBooleanExtra("post", false)) {
            Notifier.post(this);
            finish();
            return;
        }
        TextView tv = new TextView(this);
        tv.setText("点一下：立即发高优先级通知（也可 adb broadcast -n com.lg.testnotif/.PostReceiver）");
        tv.setTextSize(20);
        setContentView(tv);
        tv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Toast.makeText(MainActivity.this, "已发通知", Toast.LENGTH_SHORT).show();
                Notifier.post(MainActivity.this);
                finish();
            }
        });
    }
}
