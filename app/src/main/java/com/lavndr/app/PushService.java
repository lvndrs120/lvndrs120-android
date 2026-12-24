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
        String title = remote != null && remote.getTitle() != null ? remote.getTitle() : data.get("title");
        String body = remote != null && remote.getBody() != null ? remote.getBody() : data.get("body");
        if (body == null || body.isEmpty()) body = data.get("msg");
        if (title == null || title.trim().isEmpty()) title = "LAVNDR120";
        if (body == null) body = "";

        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder notification = new NotificationCompat.Builder(this, App.CH)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setColor(0xFFC9A84C)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(data.getOrDefault("category", NotificationCompat.CATEGORY_MESSAGE))
            .setAutoCancel(true)
            .setSound(Uri.parse("android.resource://" + getPackageName() + "/" + R.raw.lavndr_alert))
            .setVibrate(new long[]{0, 220, 120, 220, 120, 420})
            .setContentIntent(pi);
        try {
            ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE))
                .notify((int) (System.currentTimeMillis() % Integer.MAX_VALUE), notification.build());
        } catch (SecurityException ignored) {}
    }
}
