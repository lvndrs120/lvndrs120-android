package com.lavndr.app;

import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import androidx.core.app.NotificationCompat;
import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;
import java.util.Map;

public class PushService extends FirebaseMessagingService {
    @Override public void onNewToken(String token) {
        getSharedPreferences("mkt_push", Context.MODE_PRIVATE).edit().putString("fcm", token).remove("tok_err").apply();
        MainActivity.onFcmTokenChanged(token);
    }

    @Override public void onMessageReceived(RemoteMessage msg) {
        Map<String, String> data = msg.getData();
        RemoteMessage.Notification remote = msg.getNotification();
        String title = data.get("title");
        if (title == null || title.trim().isEmpty()) title = remote == null ? null : remote.getTitle();
        if (title == null || title.trim().isEmpty()) title = "LAVNDR120";
        String body = data.get("body");
        if (body == null || body.trim().isEmpty()) body = remote == null ? null : remote.getBody();
        if (body == null || body.trim().isEmpty()) body = data.get("msg");
        if (title == null || title.trim().isEmpty() || body == null || body.trim().isEmpty()) return;

        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String category = data.getOrDefault("category", NotificationCompat.CATEGORY_MESSAGE);
        NotificationCompat.Builder notification = new NotificationCompat.Builder(this, App.CH)
            .setSmallIcon(R.drawable.ic_stat_lavndr)
            .setColor(0xFFC9A84C)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(category)
            .setAutoCancel(true)
            .setSound(Uri.parse("android.resource://" + getPackageName() + "/" + R.raw.lavndr_alert))
            .setVibrate(new long[]{0, 220, 120, 220, 120, 420})
            .setContentIntent(pi);
        try {
            ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE))
                .notify((int) System.currentTimeMillis(), notification.build());
        } catch (SecurityException ignored) {}
    }
}
