package com.metrosuite.metrogram;

import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Pure Android 4.2.2 (API 17) TDLib 1.8.71 JSON client engine via UTF-8 byte[] JNI bridge.
 * Zero Google Play Services, zero AndroidX bloat, statically linked modern OpenSSL inside libtdjson.so.
 */
public final class TdBridge {

    private static final String TAG = "MetroGramTD";

    public static final int CAT_PRIVATE = 0;
    public static final int CAT_GROUP   = 1;
    public static final int CAT_CHANNEL = 2;

    public static final class ChatItem {
        public long id;
        public String title = "";
        public int category = CAT_PRIVATE;
        public long order = 0L;
        public int unreadCount = 0;
        public long lastMessageId = 0L;
        public String lastMessageText = "";
        public int lastMessageDate = 0;
        public boolean lastMessageOutgoing = false;
        public int photoFileId = 0;
        public String photoPath = "";
        public boolean pinned = false;
        public long privateUserId = 0L;
    }

    public static final class UserItem {
        public long id;
        public String firstName = "";
        public String lastName = "";
        public String username = "";
        public String phone = "";
        public boolean online = false;
        public int photoFileId = 0;
        public String photoPath = "";

        public String fullName() {
            String n = (firstName + " " + lastName).trim();
            if (n.length() > 0) return n;
            if (username.length() > 0) return "@" + username;
            return "User " + id;
        }
    }

    public static final class MsgItem {
        public long id;
        public long chatId;
        public long senderId;
        public String senderName = "";
        public boolean outgoing;
        public int date;
        public String text = "";
        public String mediaLabel = "";
        public int photoFileId = 0;
        public String photoPath = "";
    }

    public interface Listener {
        void onAuthStateChanged(String authState, String extraInfo);
        void onConnectionStateChanged(String state);
        void onChatsUpdated();
        void onMessagesUpdated(long chatId);
        void onError(String message);
    }

    public interface IncomingMessageCallback {
        void onIncomingMessage(long chatId, String chatTitle, String senderName, String text);
    }

    private static native boolean nativeInit();
    private static native int nativeCreateClientId();
    private static native void nativeSend(int clientId, byte[] jsonUtf8);
    private static native byte[] nativeReceive(double timeoutSec);
    private static native byte[] nativeExecute(byte[] jsonUtf8);

    private static boolean nativeLoaded = false;
    private static String nativeLoadError = null;

    static {
        try {
            System.loadLibrary("tdjson");
            System.loadLibrary("metrotd");
            nativeLoaded = nativeInit();
            if (!nativeLoaded) nativeLoadError = "nativeInit() could not resolve libtdjson symbols";
        } catch (Throwable t) {
            nativeLoaded = false;
            nativeLoadError = t.getClass().getSimpleName() + ": " + t.getMessage();
            Log.e(TAG, "Failed to load TDLib native libs", t);
        }
    }

    private static TdBridge instance;

    private final Context appCtx;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<Listener>();
    private IncomingMessageCallback incomingCallback;

    private volatile int clientId = -1;
    private volatile boolean started = false;
    private volatile String authState = "initializing";
    private volatile String authExtra = "";
    private volatile String connectionState = "Connecting...";
    private volatile long myUserId = 0L;
    private volatile long activeChatId = 0L;

    private final Map<Long, ChatItem> chats = new ConcurrentHashMap<Long, ChatItem>();
    private final Map<Long, UserItem> users = new ConcurrentHashMap<Long, UserItem>();
    private final List<Long> contactUserIds = new CopyOnWriteArrayList<Long>();
    private final Map<Long, List<MsgItem>> messagesByChat = new ConcurrentHashMap<Long, List<MsgItem>>();
    private final Map<Integer, String> filePaths = new ConcurrentHashMap<Integer, String>();
    private final AtomicInteger extraSeq = new AtomicInteger(1);
    private final Map<String, JSONObjectCallback> pendingCallbacks = new ConcurrentHashMap<String, JSONObjectCallback>();

    public interface JSONObjectCallback {
        void onResult(JSONObject obj);
    }

    private TdBridge(Context ctx) {
        this.appCtx = ctx.getApplicationContext();
    }

    public static synchronized TdBridge getInstance(Context ctx) {
        if (instance == null) {
            instance = new TdBridge(ctx);
        }
        return instance;
    }

    public static boolean isNativeLoaded() { return nativeLoaded; }
    public static String getNativeLoadError() { return nativeLoadError; }

    public void addListener(Listener l) {
        if (l != null && !listeners.contains(l)) listeners.add(l);
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    public void setIncomingCallback(IncomingMessageCallback cb) {
        this.incomingCallback = cb;
    }

    public String getAuthState() { return authState; }
    public String getAuthExtra() { return authExtra; }
    public String getConnectionState() { return connectionState; }
    public long getMyUserId() { return myUserId; }
    public void setActiveChatId(long chatId) { this.activeChatId = chatId; }

    public synchronized void ensureStarted() {
        if (started) return;
        if (!nativeLoaded) {
            authState = "native_error";
            authExtra = nativeLoadError != null ? nativeLoadError : "libtdjson.so unavailable";
            notifyAuth();
            return;
        }
        started = true;
        try {
            JSONObject logReq = new JSONObject();
            logReq.put("@type", "setLogVerbosityLevel");
            logReq.put("new_verbosity_level", 1);
            executeSync(logReq);
        } catch (Throwable ignored) {}

        clientId = nativeCreateClientId();
        Thread rx = new Thread(new Runnable() {
            @Override
            public void run() {
                receiveLoop();
            }
        }, "MetroGram-TDLib-RX");
        rx.setDaemon(true);
        rx.start();

        // Trigger initial getAuthorizationState
        try {
            JSONObject req = new JSONObject();
            req.put("@type", "getAuthorizationState");
            send(req, null);
        } catch (Throwable ignored) {}
    }

    public void submitTdlibParametersIfReady() {
        if (!MetroGramPrefs.hasApiCredentials(appCtx)) {
            authState = "need_api_credentials";
            authExtra = "";
            notifyAuth();
            return;
        }
        try {
            File dbDir = new File(appCtx.getFilesDir(), "tdlib_db");
            File filesDir = new File(appCtx.getFilesDir(), "tdlib_files");
            if (!dbDir.exists()) dbDir.mkdirs();
            if (!filesDir.exists()) filesDir.mkdirs();

            JSONObject req = new JSONObject();
            req.put("@type", "setTdlibParameters");
            req.put("use_test_dc", false);
            req.put("database_directory", dbDir.getAbsolutePath());
            req.put("files_directory", filesDir.getAbsolutePath());
            req.put("database_encryption_key", "");
            req.put("use_file_database", true);
            req.put("use_chat_info_database", true);
            req.put("use_message_database", true);
            req.put("use_secret_chats", false);
            req.put("api_id", MetroGramPrefs.getApiId(appCtx));
            req.put("api_hash", MetroGramPrefs.getApiHash(appCtx));
            req.put("system_language_code", Locale.getDefault().getLanguage());
            req.put("device_model", Build.MANUFACTURER + " " + Build.MODEL);
            req.put("system_version", "Android " + Build.VERSION.RELEASE);
            req.put("application_version", "1.0.0");
            send(req, null);
        } catch (Throwable t) {
            notifyError("TDLib params error: " + t.getMessage());
        }
    }

    public void sendPhoneNumber(String phone) {
        try {
            JSONObject req = new JSONObject();
            req.put("@type", "setAuthenticationPhoneNumber");
            req.put("phone_number", phone.trim());
            send(req, null);
        } catch (Throwable t) {
            notifyError(t.getMessage());
        }
    }

    public void requestQrCodeLogin() {
        try {
            JSONObject req = new JSONObject();
            req.put("@type", "requestQrCodeAuthentication");
            req.put("other_user_ids", new JSONArray());
            send(req, null);
        } catch (Throwable t) {
            notifyError(t.getMessage());
        }
    }

    public void sendAuthCode(String code) {
        try {
            JSONObject req = new JSONObject();
            req.put("@type", "checkAuthenticationCode");
            req.put("code", code.trim());
            send(req, null);
        } catch (Throwable t) {
            notifyError(t.getMessage());
        }
    }

    public void sendAuthPassword(String password) {
        try {
            JSONObject req = new JSONObject();
            req.put("@type", "checkAuthenticationPassword");
            req.put("password", password);
            send(req, null);
        } catch (Throwable t) {
            notifyError(t.getMessage());
        }
    }

    public void logOut() {
        try {
            JSONObject req = new JSONObject();
            req.put("@type", "logOut");
            send(req, null);
        } catch (Throwable ignored) {}
    }

    public void loadChats(int limit) {
        try {
            JSONObject req = new JSONObject();
            req.put("@type", "loadChats");
            JSONObject list = new JSONObject();
            list.put("@type", "chatListMain");
            req.put("chat_list", list);
            req.put("limit", limit);
            send(req, null);
        } catch (Throwable ignored) {}
    }

    public void loadContacts() {
        try {
            JSONObject req = new JSONObject();
            req.put("@type", "getContacts");
            send(req, new JSONObjectCallback() {
                @Override
                public void onResult(JSONObject obj) {
                    JSONArray ids = obj.optJSONArray("user_ids");
                    if (ids != null) {
                        contactUserIds.clear();
                        for (int i = 0; i < ids.length(); i++) {
                            long uid = ids.optLong(i);
                            if (uid != 0) contactUserIds.add(uid);
                        }
                        notifyChatsUpdated();
                    }
                }
            });
        } catch (Throwable ignored) {}
    }

    public void openChat(long chatId) {
        activeChatId = chatId;
        try {
            JSONObject req = new JSONObject();
            req.put("@type", "openChat");
            req.put("chat_id", chatId);
            send(req, null);
        } catch (Throwable ignored) {}
        loadChatHistory(chatId, 0L, 40);
    }

    public void closeChat(long chatId) {
        if (activeChatId == chatId) activeChatId = 0L;
        try {
            JSONObject req = new JSONObject();
            req.put("@type", "closeChat");
            req.put("chat_id", chatId);
            send(req, null);
        } catch (Throwable ignored) {}
    }

    public void loadChatHistory(final long chatId, long fromMessageId, int limit) {
        try {
            JSONObject req = new JSONObject();
            req.put("@type", "getChatHistory");
            req.put("chat_id", chatId);
            req.put("from_message_id", fromMessageId);
            req.put("offset", 0);
            req.put("limit", limit);
            req.put("only_local", false);
            send(req, new JSONObjectCallback() {
                @Override
                public void onResult(JSONObject obj) {
                    JSONArray arr = obj.optJSONArray("messages");
                    if (arr == null) return;
                    List<MsgItem> list = getOrCreateMsgList(chatId);
                    synchronized (list) {
                        for (int i = 0; i < arr.length(); i++) {
                            MsgItem m = parseMessage(arr.optJSONObject(i));
                            if (m != null) upsertMsgLocked(list, m);
                        }
                        sortMsgsLocked(list);
                        if (!list.isEmpty()) {
                            markAsRead(chatId, list.get(list.size() - 1).id);
                        }
                    }
                    notifyMessagesUpdated(chatId);
                }
            });
        } catch (Throwable ignored) {}
    }

    public void sendTextMessage(final long chatId, String text, long replyToMsgId) {
        if (text == null || text.trim().length() == 0) return;
        try {
            JSONObject req = new JSONObject();
            req.put("@type", "sendMessage");
            req.put("chat_id", chatId);
            if (replyToMsgId > 0) {
                JSONObject reply = new JSONObject();
                reply.put("@type", "inputMessageReplyToMessage");
                reply.put("message_id", replyToMsgId);
                req.put("reply_to", reply);
            }
            JSONObject content = new JSONObject();
            content.put("@type", "inputMessageText");
            JSONObject ft = new JSONObject();
            ft.put("@type", "formattedText");
            ft.put("text", text.trim());
            content.put("text", ft);
            req.put("input_message_content", content);
            send(req, null);
        } catch (Throwable t) {
            notifyError("Send failed: " + t.getMessage());
        }
    }

    public void sendPhotoMessage(final long chatId, String localFilePath, String caption) {
        if (localFilePath == null || localFilePath.length() == 0) return;
        try {
            JSONObject req = new JSONObject();
            req.put("@type", "sendMessage");
            req.put("chat_id", chatId);
            JSONObject content = new JSONObject();
            content.put("@type", "inputMessagePhoto");
            JSONObject photo = new JSONObject();
            photo.put("@type", "inputFileLocal");
            photo.put("path", localFilePath);
            content.put("photo", photo);
            if (caption != null && caption.trim().length() > 0) {
                JSONObject cap = new JSONObject();
                cap.put("@type", "formattedText");
                cap.put("text", caption.trim());
                content.put("caption", cap);
            }
            req.put("input_message_content", content);
            send(req, null);
        } catch (Throwable t) {
            notifyError("Photo send failed: " + t.getMessage());
        }
    }

    public void deleteMessage(long chatId, long msgId) {
        try {
            JSONObject req = new JSONObject();
            req.put("@type", "deleteMessages");
            req.put("chat_id", chatId);
            JSONArray ids = new JSONArray();
            ids.put(msgId);
            req.put("message_ids", ids);
            req.put("revoke", true);
            send(req, null);
        } catch (Throwable ignored) {}
    }

    public void markAsRead(long chatId, long msgId) {
        try {
            JSONObject req = new JSONObject();
            req.put("@type", "viewMessages");
            req.put("chat_id", chatId);
            JSONArray ids = new JSONArray();
            ids.put(msgId);
            req.put("message_ids", ids);
            req.put("force_read", true);
            send(req, null);
        } catch (Throwable ignored) {}
    }

    public void searchPublicChat(String username, final JSONObjectCallback cb) {
        try {
            String clean = username.trim();
            if (clean.startsWith("@")) clean = clean.substring(1);
            JSONObject req = new JSONObject();
            req.put("@type", "searchPublicChat");
            req.put("username", clean);
            send(req, cb);
        } catch (Throwable ignored) {}
    }

    public void createPrivateChat(long userId, final JSONObjectCallback cb) {
        try {
            JSONObject req = new JSONObject();
            req.put("@type", "createPrivateChat");
            req.put("user_id", userId);
            req.put("force", false);
            send(req, cb);
        } catch (Throwable ignored) {}
    }

    public void requestFileDownload(int fileId, int priority) {
        if (fileId <= 0) return;
        String existing = filePaths.get(fileId);
        if (existing != null && existing.length() > 0 && new File(existing).exists()) return;
        try {
            JSONObject req = new JSONObject();
            req.put("@type", "downloadFile");
            req.put("file_id", fileId);
            req.put("priority", priority);
            req.put("offset", 0);
            req.put("limit", 0);
            req.put("synchronous", false);
            send(req, null);
        } catch (Throwable ignored) {}
    }

    public List<ChatItem> getSortedChats(int categoryFilter, String query) {
        List<ChatItem> out = new ArrayList<ChatItem>();
        String q = query != null ? query.trim().toLowerCase(Locale.US) : "";
        for (ChatItem c : chats.values()) {
            if (categoryFilter >= 0 && c.category != categoryFilter) continue;
            if (q.length() > 0) {
                String hay = (c.title + " " + c.lastMessageText).toLowerCase(Locale.US);
                if (!hay.contains(q)) continue;
            }
            if (c.photoFileId > 0 && (c.photoPath == null || c.photoPath.length() == 0)) {
                String fp = filePaths.get(c.photoFileId);
                if (fp != null) c.photoPath = fp;
            }
            out.add(c);
        }
        Collections.sort(out, new Comparator<ChatItem>() {
            @Override
            public int compare(ChatItem a, ChatItem b) {
                if (b.order > a.order) return 1;
                if (b.order < a.order) return -1;
                if (b.lastMessageDate > a.lastMessageDate) return 1;
                if (b.lastMessageDate < a.lastMessageDate) return -1;
                return a.title.compareToIgnoreCase(b.title);
            }
        });
        return out;
    }

    public List<UserItem> getContacts(String query) {
        List<UserItem> out = new ArrayList<UserItem>();
        String q = query != null ? query.trim().toLowerCase(Locale.US) : "";
        for (Long uid : contactUserIds) {
            UserItem u = users.get(uid);
            if (u == null) continue;
            if (q.length() > 0) {
                String hay = (u.fullName() + " " + u.username + " " + u.phone).toLowerCase(Locale.US);
                if (!hay.contains(q)) continue;
            }
            out.add(u);
        }
        Collections.sort(out, new Comparator<UserItem>() {
            @Override
            public int compare(UserItem a, UserItem b) {
                return a.fullName().compareToIgnoreCase(b.fullName());
            }
        });
        return out;
    }

    public ChatItem getChat(long chatId) {
        return chats.get(chatId);
    }

    public String getChatSubtitle(ChatItem c) {
        if (c == null) return "";
        if (c.category == CAT_CHANNEL) return "channel";
        if (c.category == CAT_GROUP) return "group";
        UserItem u = users.get(c.privateUserId);
        if (u != null) {
            if (u.online) return "online";
            if (u.username.length() > 0) return "@" + u.username;
        }
        return "private chat";
    }

    public List<MsgItem> getMessagesSnapshot(long chatId) {
        List<MsgItem> list = messagesByChat.get(chatId);
        if (list == null) return new ArrayList<MsgItem>();
        synchronized (list) {
            for (MsgItem m : list) {
                if (m.photoFileId > 0 && (m.photoPath == null || m.photoPath.length() == 0)) {
                    String fp = filePaths.get(m.photoFileId);
                    if (fp != null) m.photoPath = fp;
                }
            }
            return new ArrayList<MsgItem>(list);
        }
    }

    public String getFilePath(int fileId) {
        return filePaths.get(fileId);
    }

    // ---- Low-level TDLib JSON I/O ----

    private void send(JSONObject req, JSONObjectCallback cb) {
        if (clientId < 0 || req == null) return;
        try {
            if (cb != null) {
                String extra = "mg_" + extraSeq.getAndIncrement();
                req.put("@extra", extra);
                pendingCallbacks.put(extra, cb);
            }
            byte[] bytes = req.toString().getBytes("UTF-8");
            nativeSend(clientId, bytes);
        } catch (Throwable t) {
            Log.e(TAG, "send failed", t);
        }
    }

    private JSONObject executeSync(JSONObject req) {
        try {
            byte[] res = nativeExecute(req.toString().getBytes("UTF-8"));
            if (res != null && res.length > 0) {
                return new JSONObject(new String(res, "UTF-8"));
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private void receiveLoop() {
        while (started) {
            try {
                byte[] raw = nativeReceive(1.0);
                if (raw == null || raw.length == 0) continue;
                String jsonStr = new String(raw, "UTF-8");
                JSONObject obj = new JSONObject(jsonStr);
                handleObject(obj);
            } catch (Throwable t) {
                Log.e(TAG, "receiveLoop error", t);
                try { Thread.sleep(250); } catch (InterruptedException ignored) {}
            }
        }
    }

    private void handleObject(JSONObject obj) {
        String type = obj.optString("@type", "");
        String extra = obj.optString("@extra", "");

        if (extra.length() > 0) {
            JSONObjectCallback cb = pendingCallbacks.remove(extra);
            if (cb != null) {
                if ("error".equals(type)) {
                    notifyError(obj.optString("message", "TDLib error"));
                } else {
                    cb.onResult(obj);
                }
                return;
            }
        }

        if ("error".equals(type)) {
            int code = obj.optInt("code", 0);
            String msg = obj.optString("message", "");
            // Ignore benign 404 loadChats end-of-list
            if (!(code == 404 && msg.length() == 0)) {
                notifyError("Telegram (" + code + "): " + msg);
            }
            return;
        }

        if ("updateAuthorizationState".equals(type)) {
            handleAuthState(obj.optJSONObject("authorization_state"));
        } else if ("updateConnectionState".equals(type)) {
            JSONObject st = obj.optJSONObject("state");
            if (st != null) {
                String stType = st.optString("@type", "");
                if ("connectionStateReady".equals(stType)) connectionState = "Connected";
                else if ("connectionStateUpdating".equals(stType)) connectionState = "Updating...";
                else if ("connectionStateConnecting".equals(stType)) connectionState = "Connecting...";
                else if ("connectionStateConnectingToProxy".equals(stType)) connectionState = "Connecting to proxy...";
                else if ("connectionStateWaitingForNetwork".equals(stType)) connectionState = "Waiting for network...";
                notifyConnection();
            }
        } else if ("updateUser".equals(type)) {
            parseUser(obj.optJSONObject("user"));
        } else if ("updateUserStatus".equals(type)) {
            long uid = obj.optLong("user_id");
            UserItem u = users.get(uid);
            if (u != null) {
                JSONObject st = obj.optJSONObject("status");
                u.online = st != null && "userStatusOnline".equals(st.optString("@type"));
                notifyChatsUpdated();
            }
        } else if ("updateNewChat".equals(type)) {
            parseChat(obj.optJSONObject("chat"));
            notifyChatsUpdated();
        } else if ("updateChatTitle".equals(type)) {
            ChatItem c = chats.get(obj.optLong("chat_id"));
            if (c != null) {
                c.title = obj.optString("title", c.title);
                notifyChatsUpdated();
            }
        } else if ("updateChatLastMessage".equals(type)) {
            long cid = obj.optLong("chat_id");
            ChatItem c = chats.get(cid);
            if (c != null) {
                applyPositions(c, obj.optJSONArray("positions"));
                applyLastMessage(c, obj.optJSONObject("last_message"));
                notifyChatsUpdated();
            }
        } else if ("updateChatPosition".equals(type)) {
            long cid = obj.optLong("chat_id");
            ChatItem c = chats.get(cid);
            if (c != null) {
                JSONObject pos = obj.optJSONObject("position");
                if (pos != null) {
                    JSONArray one = new JSONArray();
                    one.put(pos);
                    applyPositions(c, one);
                    notifyChatsUpdated();
                }
            }
        } else if ("updateChatReadInbox".equals(type)) {
            ChatItem c = chats.get(obj.optLong("chat_id"));
            if (c != null) {
                c.unreadCount = obj.optInt("unread_count", 0);
                notifyChatsUpdated();
            }
        } else if ("updateNewMessage".equals(type)) {
            MsgItem m = parseMessage(obj.optJSONObject("message"));
            if (m != null) {
                List<MsgItem> list = getOrCreateMsgList(m.chatId);
                synchronized (list) {
                    upsertMsgLocked(list, m);
                    sortMsgsLocked(list);
                }
                notifyMessagesUpdated(m.chatId);

                // Notify background service & Metro Launcher Message Hub on incoming messages
                if (!m.outgoing && m.chatId != activeChatId && incomingCallback != null) {
                    ChatItem c = chats.get(m.chatId);
                    String title = c != null ? c.title : m.senderName;
                    String preview = m.text.length() > 0 ? m.text : m.mediaLabel;
                    if (preview.length() > 0) {
                        incomingCallback.onIncomingMessage(m.chatId, title, m.senderName, preview);
                    }
                }
            }
        } else if ("updateMessageSendSucceeded".equals(type)) {
            long oldId = obj.optLong("old_message_id");
            MsgItem m = parseMessage(obj.optJSONObject("message"));
            if (m != null) {
                List<MsgItem> list = getOrCreateMsgList(m.chatId);
                synchronized (list) {
                    for (int i = list.size() - 1; i >= 0; i--) {
                        if (list.get(i).id == oldId) list.remove(i);
                    }
                    upsertMsgLocked(list, m);
                    sortMsgsLocked(list);
                }
                notifyMessagesUpdated(m.chatId);
            }
        } else if ("updateDeleteMessages".equals(type)) {
            long cid = obj.optLong("chat_id");
            JSONArray ids = obj.optJSONArray("message_ids");
            if (ids != null) {
                List<MsgItem> list = messagesByChat.get(cid);
                if (list != null) {
                    synchronized (list) {
                        for (int k = 0; k < ids.length(); k++) {
                            long mid = ids.optLong(k);
                            for (int i = list.size() - 1; i >= 0; i--) {
                                if (list.get(i).id == mid) list.remove(i);
                            }
                        }
                    }
                    notifyMessagesUpdated(cid);
                }
            }
        } else if ("updateFile".equals(type)) {
            JSONObject f = obj.optJSONObject("file");
            if (f != null) {
                int fid = f.optInt("id", 0);
                JSONObject loc = f.optJSONObject("local");
                if (fid > 0 && loc != null && loc.optBoolean("is_downloading_completed", false)) {
                    String path = loc.optString("path", "");
                    if (path.length() > 0) {
                        filePaths.put(fid, path);
                        // Refresh any chat or active message referencing this file
                        notifyChatsUpdated();
                        if (activeChatId != 0) notifyMessagesUpdated(activeChatId);
                    }
                }
            }
        }
    }

    private void handleAuthState(JSONObject st) {
        if (st == null) return;
        String t = st.optString("@type", "");
        authState = t;
        authExtra = "";

        if ("authorizationStateWaitTdlibParameters".equals(t)) {
            submitTdlibParametersIfReady();
            return;
        } else if ("authorizationStateWaitOtherDeviceConfirmation".equals(t)) {
            authExtra = st.optString("link", "");
        } else if ("authorizationStateWaitPassword".equals(t)) {
            authExtra = st.optString("password_hint", "");
        } else if ("authorizationStateWaitCode".equals(t)) {
            JSONObject info = st.optJSONObject("code_info");
            if (info != null) {
                JSONObject ctype = info.optJSONObject("type");
                authExtra = ctype != null ? ctype.optString("@type", "") : "";
            }
        } else if ("authorizationStateReady".equals(t)) {
            fetchMe();
            loadChats(60);
            loadContacts();
        } else if ("authorizationStateClosed".equals(t)) {
            chats.clear();
            messagesByChat.clear();
            started = false;
            ensureStarted();
            return;
        }
        notifyAuth();
    }

    private void fetchMe() {
        try {
            JSONObject req = new JSONObject();
            req.put("@type", "getMe");
            send(req, new JSONObjectCallback() {
                @Override
                public void onResult(JSONObject obj) {
                    myUserId = obj.optLong("id", 0L);
                    parseUser(obj);
                }
            });
        } catch (Throwable ignored) {}
    }

    private void parseUser(JSONObject u) {
        if (u == null) return;
        long id = u.optLong("id", 0L);
        if (id == 0L) return;
        UserItem item = users.get(id);
        if (item == null) {
            item = new UserItem();
            item.id = id;
            users.put(id, item);
        }
        item.firstName = u.optString("first_name", "");
        item.lastName = u.optString("last_name", "");
        item.phone = u.optString("phone_number", "");
        JSONObject un = u.optJSONObject("usernames");
        if (un != null) {
            item.username = un.optString("editable_username", "");
        }
        JSONObject st = u.optJSONObject("status");
        item.online = st != null && "userStatusOnline".equals(st.optString("@type"));
    }

    private void parseChat(JSONObject c) {
        if (c == null) return;
        long id = c.optLong("id", 0L);
        if (id == 0L) return;
        ChatItem item = chats.get(id);
        if (item == null) {
            item = new ChatItem();
            item.id = id;
            chats.put(id, item);
        }
        item.title = c.optString("title", "Chat");
        item.unreadCount = c.optInt("unread_count", 0);

        JSONObject ct = c.optJSONObject("type");
        if (ct != null) {
            String ctName = ct.optString("@type", "");
            if ("chatTypePrivate".equals(ctName) || "chatTypeSecret".equals(ctName)) {
                item.category = CAT_PRIVATE;
                item.privateUserId = ct.optLong("user_id", 0L);
            } else if ("chatTypeSupergroup".equals(ctName)) {
                item.category = ct.optBoolean("is_channel", false) ? CAT_CHANNEL : CAT_GROUP;
            } else {
                item.category = CAT_GROUP;
            }
        }

        JSONObject photo = c.optJSONObject("photo");
        if (photo != null) {
            JSONObject small = photo.optJSONObject("small");
            if (small != null) {
                item.photoFileId = small.optInt("id", 0);
                JSONObject loc = small.optJSONObject("local");
                if (loc != null && loc.optBoolean("is_downloading_completed", false)) {
                    String p = loc.optString("path", "");
                    item.photoPath = p;
                    if (item.photoFileId > 0 && p.length() > 0) filePaths.put(item.photoFileId, p);
                } else if (item.photoFileId > 0) {
                    requestFileDownload(item.photoFileId, 4);
                }
            }
        }

        applyPositions(item, c.optJSONArray("positions"));
        applyLastMessage(item, c.optJSONObject("last_message"));
    }

    private void applyPositions(ChatItem item, JSONArray positions) {
        if (positions == null) return;
        for (int i = 0; i < positions.length(); i++) {
            JSONObject p = positions.optJSONObject(i);
            if (p == null) continue;
            JSONObject list = p.optJSONObject("list");
            if (list != null && "chatListMain".equals(list.optString("@type"))) {
                String ordStr = p.optString("order", "0");
                try { item.order = Long.parseLong(ordStr); } catch (Throwable ignored) {}
                item.pinned = p.optBoolean("is_pinned", false);
            }
        }
    }

    private void applyLastMessage(ChatItem item, JSONObject msg) {
        if (msg == null) return;
        MsgItem m = parseMessage(msg);
        if (m == null) return;
        item.lastMessageId = m.id;
        item.lastMessageDate = m.date;
        item.lastMessageOutgoing = m.outgoing;
        item.lastMessageText = m.text.length() > 0 ? m.text : m.mediaLabel;
    }

    private MsgItem parseMessage(JSONObject m) {
        if (m == null) return null;
        MsgItem item = new MsgItem();
        item.id = m.optLong("id", 0L);
        item.chatId = m.optLong("chat_id", 0L);
        item.outgoing = m.optBoolean("is_outgoing", false);
        item.date = m.optInt("date", 0);

        JSONObject sender = m.optJSONObject("sender_id");
        if (sender != null) {
            if ("messageSenderUser".equals(sender.optString("@type"))) {
                item.senderId = sender.optLong("user_id", 0L);
                UserItem u = users.get(item.senderId);
                item.senderName = u != null ? u.fullName() : (item.outgoing ? "You" : "Member");
            } else if ("messageSenderChat".equals(sender.optString("@type"))) {
                item.senderId = sender.optLong("chat_id", 0L);
                ChatItem c = chats.get(item.senderId);
                item.senderName = c != null ? c.title : "Channel";
            }
        }

        JSONObject content = m.optJSONObject("content");
        if (content != null) {
            String ct = content.optString("@type", "");
            if ("messageText".equals(ct)) {
                JSONObject ft = content.optJSONObject("text");
                item.text = ft != null ? ft.optString("text", "") : "";
            } else if ("messagePhoto".equals(ct)) {
                item.mediaLabel = "[Photo]";
                JSONObject cap = content.optJSONObject("caption");
                if (cap != null) item.text = cap.optString("text", "");
                JSONObject photo = content.optJSONObject("photo");
                JSONArray sizes = photo != null ? photo.optJSONArray("sizes") : null;
                if (sizes != null && sizes.length() > 0) {
                    // Pick a tablet-friendly medium/large photo size
                    JSONObject pick = sizes.optJSONObject(Math.min(sizes.length() - 1, 2));
                    JSONObject f = pick != null ? pick.optJSONObject("photo") : null;
                    if (f != null) {
                        item.photoFileId = f.optInt("id", 0);
                        JSONObject loc = f.optJSONObject("local");
                        if (loc != null && loc.optBoolean("is_downloading_completed", false)) {
                            String p = loc.optString("path", "");
                            item.photoPath = p;
                            if (item.photoFileId > 0 && p.length() > 0) filePaths.put(item.photoFileId, p);
                        }
                    }
                }
            } else if ("messageVideo".equals(ct)) {
                item.mediaLabel = "[Video]";
                JSONObject cap = content.optJSONObject("caption");
                if (cap != null) item.text = cap.optString("text", "");
            } else if ("messageVoiceNote".equals(ct)) {
                item.mediaLabel = "[Voice Message]";
            } else if ("messageAudio".equals(ct)) {
                item.mediaLabel = "[Audio]";
            } else if ("messageDocument".equals(ct)) {
                JSONObject doc = content.optJSONObject("document");
                String fn = doc != null ? doc.optString("file_name", "Document") : "Document";
                item.mediaLabel = "[File: " + fn + "]";
                JSONObject cap = content.optJSONObject("caption");
                if (cap != null) item.text = cap.optString("text", "");
            } else if ("messageSticker".equals(ct)) {
                JSONObject st = content.optJSONObject("sticker");
                item.mediaLabel = "[Sticker " + (st != null ? st.optString("emoji", "") : "") + "]";
            } else if ("messageAnimation".equals(ct)) {
                item.mediaLabel = "[GIF]";
            } else if ("messageCall".equals(ct)) {
                item.mediaLabel = "[Telegram Call]";
            } else {
                item.mediaLabel = "[" + ct.replace("message", "") + "]";
            }
        }
        return item;
    }

    private List<MsgItem> getOrCreateMsgList(long chatId) {
        List<MsgItem> list = messagesByChat.get(chatId);
        if (list == null) {
            list = new ArrayList<MsgItem>();
            messagesByChat.put(chatId, list);
        }
        return list;
    }

    private void upsertMsgLocked(List<MsgItem> list, MsgItem m) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id == m.id) {
                list.set(i, m);
                return;
            }
        }
        list.add(m);
    }

    private void sortMsgsLocked(List<MsgItem> list) {
        Collections.sort(list, new Comparator<MsgItem>() {
            @Override
            public int compare(MsgItem a, MsgItem b) {
                if (a.date > b.date) return 1;
                if (a.date < b.date) return -1;
                if (a.id > b.id) return 1;
                if (a.id < b.id) return -1;
                return 0;
            }
        });
    }

    private void notifyAuth() {
        final String s = authState;
        final String e = authExtra;
        mainHandler.post(new Runnable() {
            @Override public void run() {
                for (Listener l : listeners) l.onAuthStateChanged(s, e);
            }
        });
    }

    private void notifyConnection() {
        final String s = connectionState;
        mainHandler.post(new Runnable() {
            @Override public void run() {
                for (Listener l : listeners) l.onConnectionStateChanged(s);
            }
        });
    }

    private void notifyChatsUpdated() {
        mainHandler.post(new Runnable() {
            @Override public void run() {
                for (Listener l : listeners) l.onChatsUpdated();
            }
        });
    }

    private void notifyMessagesUpdated(final long chatId) {
        mainHandler.post(new Runnable() {
            @Override public void run() {
                for (Listener l : listeners) l.onMessagesUpdated(chatId);
            }
        });
    }

    private void notifyError(final String msg) {
        mainHandler.post(new Runnable() {
            @Override public void run() {
                for (Listener l : listeners) l.onError(msg);
            }
        });
    }
}
