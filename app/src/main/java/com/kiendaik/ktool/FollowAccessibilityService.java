package com.kiendaik.ktool;

import android.accessibilityservice.AccessibilityService;
import android.os.Handler;
import android.os.Looper;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.List;

public class FollowAccessibilityService extends AccessibilityService {

    private static FollowAccessibilityService instance;
    private volatile boolean waitingForFollow = false;
    private volatile boolean followClicked = false;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public static FollowAccessibilityService getInstance() {
        return instance;
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (instance == this) {
            instance = null;
        }
    }

    public void armFollowAction() {
        followClicked = false;
        waitingForFollow = true;
    }

    public void disarmFollowAction() {
        waitingForFollow = false;
    }

    public boolean isFollowClicked() {
        return followClicked;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (!waitingForFollow || followClicked) return;

        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return;

        try {
            if (tryClickFollowByText(root, "Follow") || tryClickFollowByText(root, "Theo dõi")) {
                followClicked = true;
                waitingForFollow = false;
                mainHandler.postDelayed(() -> performGlobalAction(GLOBAL_ACTION_BACK), 900);
            }
        } finally {
            root.recycle();
        }
    }

    private boolean tryClickFollowByText(AccessibilityNodeInfo root, String targetText) {
        List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByText(targetText);
        if (nodes == null || nodes.isEmpty()) return false;

        for (AccessibilityNodeInfo node : nodes) {
            if (node == null) continue;
            CharSequence txt = node.getText();
            CharSequence desc = node.getContentDescription();
            boolean exactMatch = (txt != null && txt.toString().trim().equalsIgnoreCase(targetText))
                    || (desc != null && desc.toString().trim().equalsIgnoreCase(targetText));

            if (exactMatch) {
                AccessibilityNodeInfo clickable = findClickableParent(node);
                if (clickable != null) {
                    boolean ok = clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                    if (ok) return true;
                }
            }
        }
        return false;
    }

    private AccessibilityNodeInfo findClickableParent(AccessibilityNodeInfo node) {
        AccessibilityNodeInfo current = node;
        int depth = 0;
        while (current != null && depth < 6) {
            if (current.isClickable()) {
                return current;
            }
            current = current.getParent();
            depth++;
        }
        return node;
    }

    @Override
    public void onInterrupt() {
    }
}
