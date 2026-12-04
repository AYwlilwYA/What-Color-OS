package com.lg.testnotif;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class PostReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        boolean progress = intent != null && "progress".equals(intent.getStringExtra("category"));
        Notifier.post(context, progress);
    }
}
