package com.kiendaik.ktool;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.SystemClock;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class TtcWorker {

    public interface Listener {
        void onLog(String message);
        void onFinished(String reason);
    }

    private final Context context;
    private final String token;
    private final boolean isVip;
    private final int delaySec;
    private final Listener listener;
    private volatile boolean running = true;

    public TtcWorker(Context context, String token, boolean isVip, int delaySec, Listener listener) {
        this.context = context.getApplicationContext();
        this.token = token.trim();
        this.isVip = isVip;
        this.delaySec = Math.max(2, delaySec);
        this.listener = listener;
    }

    public void stop() {
        running = false;
        FollowAccessibilityService svc = FollowAccessibilityService.getInstance();
        if (svc != null) {
            svc.disarmFollowAction();
        }
    }

    public void runLoop() {
        try {
            listener.onLog("Đang đăng nhập token TTC...");
            String loginResp = httpGet("https://tuongtaccheo.com/logintoken.php?access_token=" + urlEncode(token));
            if (loginResp == null || !loginResp.contains("\"status\":\"success\"")) {
                listener.onFinished("Token không hợp lệ hoặc đăng nhập thất bại.");
                return;
            }
            listener.onLog("Đăng nhập thành công. Bắt đầu lấy job...");

            int doneCount = 0;
            while (running) {
                String jobUrl = isVip
                        ? "https://tuongtaccheo.com/tiktok/kiemtien/subcheo/getpost.php"
                        : "https://tuongtaccheo.com/tiktok/kiemtien/subcheo/getpost.php";
                String jobsResp = httpGet(jobUrl);
                List<String> uids = extractUids(jobsResp);

                if (uids.isEmpty()) {
                    listener.onLog("Chưa có job mới, đợi 6 giây...");
                    sleepInterruptible(6000);
                    continue;
                }

                for (String uid : uids) {
                    if (!running) break;

                    FollowAccessibilityService svc = FollowAccessibilityService.getInstance();
                    if (svc == null) {
                        listener.onFinished("Dịch vụ Trợ năng chưa bật!");
                        return;
                    }

                    listener.onLog("Mở profile TikTok: " + uid);
                    svc.armFollowAction();
                    openTikTokProfile(uid);

                    long deadline = SystemClock.elapsedRealtime() + 9000L;
                    while (running && !svc.isFollowClicked() && SystemClock.elapsedRealtime() < deadline) {
                        SystemClock.sleep(250);
                    }
                    svc.disarmFollowAction();

                    if (!running) break;

                    if (svc.isFollowClicked()) {
                        SystemClock.sleep(1200);
                        String nhanUrl = "https://tuongtaccheo.com/tiktok/kiemtien/subcheo/nhantien.php?id=" + urlEncode(uid);
                        String nhanResp = httpGet(nhanUrl);
                        doneCount++;
                        boolean ok = nhanResp != null && (nhanResp.contains("200") || nhanResp.toLowerCase().contains("success"));
                        listener.onLog("Job #" + doneCount + " (" + uid + "): " + (ok ? "Nhận tiền OK" : "Đã follow, chờ duyệt"));
                    } else {
                        listener.onLog("Bỏ qua " + uid + " (không tìm thấy nút Follow)");
                    }

                    sleepInterruptible(delaySec * 1000L);
                }
            }
            listener.onFinished("Đã dừng tool. Tổng hoàn thành: " + doneCount);
        } catch (Exception e) {
            listener.onFinished("Lỗi: " + e.getMessage());
        }
    }

    private void openTikTokProfile(String uidOrUser) {
        String clean = uidOrUser.startsWith("@") ? uidOrUser.substring(1) : uidOrUser;
        Uri uri = Uri.parse("https://www.tiktok.com/@" + clean);
        Intent intent = new Intent(Intent.ACTION_VIEW, uri);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
    }

    private List<String> extractUids(String json) {
        List<String> list = new ArrayList<>();
        if (json == null || json.isEmpty()) return list;

        Matcher m1 = Pattern.compile("\"idpost\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
        while (m1.find()) {
            list.add(m1.group(1));
        }
        if (!list.isEmpty()) return list;

        Matcher m2 = Pattern.compile("\"uid\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
        while (m2.find()) {
            list.add(m2.group(1));
        }
        return list;
    }

    private String httpGet(String urlStr) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(10000);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0");

            int code = conn.getResponseCode();
            BufferedReader br = new BufferedReader(new InputStreamReader(
                    code >= 200 && code < 400 ? conn.getInputStream() : conn.getErrorStream(),
                    StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line);
            }
            br.close();
            return sb.toString();
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private String urlEncode(String s) {
        try {
            return java.net.URLEncoder.encode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    private void sleepInterruptible(long ms) {
        long end = SystemClock.elapsedRealtime() + ms;
        while (running && SystemClock.elapsedRealtime() < end) {
            SystemClock.sleep(200);
        }
    }
}
