package com.lavndr.app;

import android.app.Application;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.os.Build;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;

public class App extends Application {
    static final String CH = "lavndr_alerts_v2";
    static volatile boolean firebaseInit = false;
    static volatile String initError = "";

    @Override public void onCreate() {
        super.onCreate();
        firebaseInit = initFirebase(this);
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                NotificationChannel c = new NotificationChannel(CH, "تنبيهات LAVNDR120", NotificationManager.IMPORTANCE_HIGH);
                c.setDescription("المؤشر والاشتراكات والطلبات"); c.enableVibration(true); c.setVibrationPattern(new long[]{0, 220, 120, 220, 120, 420}); c.enableLights(true); c.setLightColor(0xFFC9A84C);
                android.media.AudioAttributes audio = new android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION).setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
                c.setSound(android.net.Uri.parse("android.resource://" + getPackageName() + "/" + R.raw.lavndr_alert), audio);
                nm.createNotificationChannel(c);
            } catch (Exception ignored) {}
        }
    }

    static boolean initFirebase(Context ctx) {
        try {
            if (!FirebaseApp.getApps(ctx).isEmpty()) { firebaseInit = true; initError = ""; return true; }
            String key = BuildConfig.FIREBASE_API_KEY;
            if (key == null || key.trim().isEmpty()) { firebaseInit = false; initError = "FIREBASE_API_KEY is missing"; return false; }
            FirebaseOptions options = new FirebaseOptions.Builder()
                .setApplicationId("1:80961964082:android:b6df1381e024a03e19542b")
                .setApiKey(key)
                .setProjectId("lvndrs120-3bd3e")
                .setGcmSenderId("80961964082")
                .build();
            FirebaseApp.initializeApp(ctx, options); firebaseInit = true; initError = ""; return true;
        } catch (Exception error) { firebaseInit = false; initError = String.valueOf(error.getMessage()); return false; }
    }
}
