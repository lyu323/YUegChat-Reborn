package com.yuegchat.app.utils;

import android.os.AsyncTask;
import android.util.Base64;
import android.util.Log;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.SSLSocketFactory;

public class EmailSender {
    private static final String AUTH_CODE = "0000000000000000";
    private static final String SENDER_EMAIL = "nobody@127.0.0.1";
    private static final String SMTP_HOST = "127.0.0.1";
    private static final int SMTP_PORT = 465;

    public interface EmailCallback {
        void onError(String str);

        void onSuccess();
    }

    public static void sendVerificationCode(String str, String str2, EmailCallback emailCallback) {
        sendEmail(str, "YUegChat 验证码", buildCodeEmail(str2), emailCallback);
    }

    private static String buildCodeEmail(String str) {
        return "<!DOCTYPE html><html><head><meta charset=\"UTF-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"></head><body style=\"margin:0;padding:0;background:#0A0E17;\"><table width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"background:#0A0E17;padding:40px 0;\"><tr><td align=\"center\"><table width=\"420\" cellpadding=\"0\" cellspacing=\"0\" style=\"background:linear-gradient(135deg,#141A26,#0F131F);border-radius:20px;border:1px solid #1E2838;overflow:hidden;box-shadow:0 0 60px rgba(0,229,255,0.08);\"><tr><td style=\"height:4px;background:linear-gradient(90deg,#00E5FF,#7C4DFF,#FF9100);\"></td></tr><tr><td align=\"center\" style=\"padding:36px 30px 8px;\"><div style=\"font-size:42px;font-weight:900;letter-spacing:6px;color:#00E5FF;text-shadow:0 0 30px rgba(0,229,255,0.5),0 0 60px rgba(0,229,255,0.2);font-family:'Courier New',monospace;\">YUegChat</div><div style=\"font-size:11px;color:#7C4DFF;letter-spacing:8px;margin-top:4px;font-family:'Courier New',monospace;\">ENCRYPTED COMMUNICATION</div></td></tr><tr><td style=\"padding:0 30px;\"><div style=\"height:1px;background:linear-gradient(90deg,transparent,#1E2838,transparent);\"></div></td></tr><tr><td align=\"center\" style=\"padding:28px 30px 6px;\"><div style=\"font-size:16px;color:#B3FFFFFF;letter-spacing:4px;font-family:'Courier New',monospace;\">◆ 验 证 码 ◆</div></td></tr><tr><td align=\"center\" style=\"padding:10px 30px 18px;\"><table cellpadding=\"0\" cellspacing=\"0\" style=\"background:#000;border:2px solid #00E5FF;border-radius:14px;box-shadow:0 0 30px rgba(0,229,255,0.3),inset 0 0 20px rgba(0,229,255,0.05);\"><tr><td style=\"padding:18px 32px;font-size:36px;font-weight:900;letter-spacing:14px;color:#00E5FF;font-family:'Courier New',monospace;text-shadow:0 0 20px rgba(0,229,255,0.6);\">" + str + "</td></tr></table></td></tr><tr><td align=\"center\" style=\"padding:6px 30px 8px;\"><div style=\"font-size:11px;color:#44FFFFFF;font-family:'Courier New',monospace;\">⏳ 有效期 30 分钟 | 请勿泄露</div></td></tr><tr><td style=\"padding:0 30px;\"><div style=\"height:1px;background:linear-gradient(90deg,transparent,#1E2838,transparent);\"></div></td></tr><tr><td align=\"center\" style=\"padding:16px 30px 28px;\"><div style=\"font-size:10px;color:#44FFFFFF;line-height:1.8;font-family:'Courier New',monospace;\">🔒 AES-256 端到端加密保护<br>⚡ 极速安全通信 | 全球互联<br>💎 YUegChat — 你的隐私，我们的使命</div></td></tr><tr><td style=\"height:3px;background:linear-gradient(90deg,#FF9100,#7C4DFF,#00E5FF);\"></td></tr></table><div style=\"margin-top:18px;font-size:9px;color:#22FFFFFF;letter-spacing:2px;font-family:'Courier New',monospace;\">YUEGCHAT SECURE SYSTEM v2.0</div></td></tr></table></body></html>";
    }

    public static void sendNotification(String str, String str2, String str3, EmailCallback emailCallback) {
        sendEmail(str, str2, str3, emailCallback);
    }

    private static void sendEmail(final String str, final String str2, final String str3, final EmailCallback emailCallback) {
        new AsyncTask<Void, Void, String>() { // from class: com.yuegchat.app.utils.EmailSender.1
                        @Override // android.os.AsyncTask
            public String doInBackground(Void... voidArr) {
                try {
                    Socket createSocket = ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(EmailSender.SMTP_HOST, EmailSender.SMTP_PORT);
                    OutputStream outputStream = createSocket.getOutputStream();
                    BufferedReader bufferedReader = new BufferedReader(new InputStreamReader(createSocket.getInputStream(), "UTF-8"));
                    EmailSender.readResp(bufferedReader);
                    EmailSender.sendCmd(outputStream, bufferedReader, "EHLO yuegchat\r\n");
                    EmailSender.sendCmd(outputStream, bufferedReader, "AUTH LOGIN\r\n");
                    EmailSender.sendCmd(outputStream, bufferedReader, Base64.encodeToString(EmailSender.SENDER_EMAIL.getBytes("UTF-8"), 2) + "\r\n");
                    EmailSender.sendCmd(outputStream, bufferedReader, Base64.encodeToString(EmailSender.AUTH_CODE.getBytes("UTF-8"), 2) + "\r\n");
                    EmailSender.sendCmd(outputStream, bufferedReader, "MAIL FROM:<nobody@127.0.0.1>\r\n");
                    EmailSender.sendCmd(outputStream, bufferedReader, "RCPT TO:<" + str + ">\r\n");
                    EmailSender.sendCmd(outputStream, bufferedReader, "DATA\r\n");
                    EmailSender.sendCmd(outputStream, bufferedReader, ("From: YUegChat <nobody@127.0.0.1>\r\nTo: " + str + "\r\nSubject: =?UTF-8?B?" + Base64.encodeToString(str2.getBytes(StandardCharsets.UTF_8), 2) + "?=\r\nMIME-Version: 1.0\r\nContent-Type: text/html; charset=UTF-8\r\n\r\n" + str3) + "\r\n.\r\n");
                    EmailSender.sendCmd(outputStream, bufferedReader, "QUIT\r\n");
                    createSocket.close();
                    return null;
                } catch (Exception e) {
                    Log.e("EmailSender", "Error", e);
                    return ApiClient.ERR_CONNECT;
                }
            }

                        @Override // android.os.AsyncTask
            public void onPostExecute(String str4) {
                if (str4 == null) {
                    emailCallback.onSuccess();
                } else {
                    emailCallback.onError(str4);
                }
            }
        }.execute(new Void[0]);
    }

        public static void sendCmd(OutputStream outputStream, BufferedReader bufferedReader, String str) throws Exception {
        outputStream.write(str.getBytes("UTF-8"));
        outputStream.flush();
        readResp(bufferedReader);
    }

        public static void readResp(BufferedReader bufferedReader) throws Exception {
        while (true) {
            String readLine = bufferedReader.readLine();
            if (readLine == null) {
                return;
            }
            if (readLine.length() > 3 && readLine.charAt(3) == ' ') {
                return;
            }
        }
    }
}
