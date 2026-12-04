package com.lg.testnotif;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;

final class Notifier {

    private static final String CHANNEL_ID = "test_hu";
    private static final String CHANNEL_PROGRESS = "test_hu_progress";

    private Notifier() {
    }

    static void post(Context ctx) {
        post(ctx, false);
    }

    static void post(Context ctx, boolean progress) {
        NotificationManager nm = ctx.getSystemService(NotificationManager.class);
        String id = progress ? CHANNEL_PROGRESS : CHANNEL_ID;
        NotificationChannel ch = new NotificationChannel(
                id, progress ? "Test Progress" : "Test HeadsUp", NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription("heads-up test channel");
        ch.setShowBadge(true);
        ch.setLockscreenVisibility(Notification.VISIBILITY_PRIVATE);
        nm.createNotificationChannel(ch);
        Notification.Builder b = new Notification.Builder(ctx, id)
                .setContentTitle(progress ? "LG 进度通知" : "LG HeadsUp 测试")
                .setContentText(progress ? "进度类通知横幅测试" : "通知横幅抓屏测试")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setPriority(Notification.PRIORITY_MAX)
                .setCategory(progress ? Notification.CATEGORY_PROGRESS : Notification.CATEGORY_MESSAGE)
                .setAutoCancel(true);
        if (progress) {
            b.setProgress(100, 40, false);
        }
        nm.notify((int) (System.currentTimeMillis() % 1_000_000), b.build());
    }
}
