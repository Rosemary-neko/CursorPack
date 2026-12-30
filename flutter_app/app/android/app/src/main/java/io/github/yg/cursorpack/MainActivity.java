package io.github.yg.cursorpack;

import android.content.Intent;
import io.github.yg.cursorpack.ui.CursorBridge;
import io.flutter.embedding.android.FlutterActivity;
import io.flutter.embedding.engine.FlutterEngine;

public class MainActivity extends FlutterActivity {
    private CursorBridge bridge;

    @Override
    public void configureFlutterEngine(FlutterEngine flutterEngine) {
        super.configureFlutterEngine(flutterEngine);
        CursorBridge b = new CursorBridge(getApplicationContext(), flutterEngine.getDartExecutor().getBinaryMessenger());
        bridge = b;
        b.attachActivity(this);
        b.register();
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (bridge != null) bridge.handleActivityResult(requestCode, resultCode, data);
    }

    @Override
    public void onDestroy() {
        if (bridge != null) bridge.dispose();
        bridge = null;
        super.onDestroy();
    }
}
