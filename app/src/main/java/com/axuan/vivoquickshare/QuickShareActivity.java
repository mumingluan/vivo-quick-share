package com.axuan.vivoquickshare;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

public final class QuickShareActivity extends Activity {
    private static final String GMS = "com.google.android.gms";
    private static final String RECEIVE = "com.axuan.vivoquickshare.RECEIVE";

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        boolean receive = RECEIVE.equals(getIntent().getAction());
        // Only launch a fixed Google action. Never forward caller data or grants.
        Intent target = receive
                ? new Intent(GMS + ".RECEIVE_NEARBY").setType("*/*")
                : new Intent(GMS + ".settings.SHARING");
        target.setPackage(GMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(target);
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(this, R.string.unavailable, Toast.LENGTH_LONG).show();
        } finally {
            finish();
        }
    }
}
