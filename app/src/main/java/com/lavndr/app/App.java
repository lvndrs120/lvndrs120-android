package com.lavndr.app;

import android.app.Application;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.os.Build;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;

public class App extends Application {
    static final String CH = "mkt_alerts_v1";

    @Override public void onCreate() {
        super.onCreate();
        initFirebase(this);
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                NotificationChannel c = new NotificationChannel(CH, "إشعارات المؤشر", NotificationManager.IMPORTANCE_HIGH);
                c.enableVibration(true);
                nm.createNotificationChannel(c);
            } catch (Exception ignored) {}
        }
    }

    static boolean initFirebase(Context ctx) {
        try {
            if (!FirebaseApp.getApps(ctx).isEmpty()) return true;
            String key = BuildConfig.FIREBASE_API_KEY;
            if (key == null || key.trim().isEmpty()) return false;
            FirebaseOptions options = new FirebaseOptions.Builder()
                .setApplicationId("1:80961964082:android:b6df1381e024a03e19542b")
                .setApiKey(key)
                .setProjectId("lvndrs120-3bd3e")
                .setGcmSenderId("80961964082")
                .build();
            FirebaseApp.initializeApp(ctx, options);
            return true;
        } catch (Exception ignored) { return false; }
    }
}
