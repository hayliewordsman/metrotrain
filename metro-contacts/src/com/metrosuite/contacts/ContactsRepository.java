package com.metrosuite.contacts;

import android.content.ContentProviderOperation;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.provider.ContactsContract;

import android.content.ContentUris;
import android.graphics.drawable.BitmapDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Android 4.2.2 ContactsContract repository mirroring AOSP 4.2.2 Contacts data operations:
 * reads, searches, adds, edits, stars, and deletes real system contacts.
 */
public final class ContactsRepository {

    public static final class ContactItem {
        public final long id;
        public final String lookupKey;
        public final String displayName;
        public final boolean starred;
        public final char section;
        /** True for the device owner's "me" profile (ContactsContract.Profile). */
        public boolean isProfile = false;
        public List<String> phones = new ArrayList<String>();
        public List<String> emails = new ArrayList<String>();
        public String note = "";

        public ContactItem(long id, String lookupKey, String displayName, boolean starred) {
            this.id = id;
            this.lookupKey = lookupKey;
            this.displayName = (displayName != null && displayName.trim().length() > 0) ? displayName.trim() : "(No Name)";
            this.starred = starred;
            char c = Character.toLowerCase(this.displayName.charAt(0));
            this.section = (c >= 'a' && c <= 'z') ? c : '#';
        }
    }

    private ContactsRepository() {}

    public static List<ContactItem> loadContacts(Context ctx) {
        List<ContactItem> out = new ArrayList<ContactItem>();
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(
                    ContactsContract.Contacts.CONTENT_URI,
                    new String[] {
                        ContactsContract.Contacts._ID,
                        ContactsContract.Contacts.LOOKUP_KEY,
                        ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
                        ContactsContract.Contacts.STARRED
                    },
                    null, null,
                    ContactsContract.Contacts.DISPLAY_NAME_PRIMARY + " COLLATE NOCASE ASC");
            if (c != null) {
                while (c.moveToNext()) {
                    out.add(new ContactItem(
                            c.getLong(0), c.getString(1), c.getString(2), c.getInt(3) == 1));
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.close();
        }
        return out;
    }

    /** The contact's Data directory (works for both normal contacts and the "me" profile). */
    private static Uri dataDirFor(ContactItem item) {
        Uri base = item.isProfile ? ContactsContract.Profile.CONTENT_URI
                : ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, item.id);
        return Uri.withAppendedPath(base, ContactsContract.Contacts.Data.CONTENT_DIRECTORY);
    }

    public static void populateDetails(Context ctx, ContactItem item) {
        item.phones.clear();
        item.emails.clear();
        item.note = "";
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(dataDirFor(item),
                    new String[] { ContactsContract.Data.MIMETYPE, ContactsContract.Data.DATA1 },
                    null, null, null);
            if (c != null) {
                while (c.moveToNext()) {
                    String mime = c.getString(0);
                    String val = c.getString(1);
                    if (mime == null || val == null || val.trim().length() == 0) continue;
                    if (ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE.equals(mime)) {
                        if (!item.phones.contains(val)) item.phones.add(val);
                    } else if (ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE.equals(mime)) {
                        if (!item.emails.contains(val)) item.emails.add(val);
                    } else if (ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE.equals(mime)) {
                        if (item.note.length() == 0) item.note = val;
                    }
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.close();
        }
    }

    /** Loads the device owner's "me" card, or null if no profile has been set up yet. */
    public static ContactItem loadProfile(Context ctx) {
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(ContactsContract.Profile.CONTENT_URI,
                    new String[] {
                        ContactsContract.Contacts._ID,
                        ContactsContract.Contacts.LOOKUP_KEY,
                        ContactsContract.Contacts.DISPLAY_NAME_PRIMARY
                    }, null, null, null);
            if (c != null && c.moveToFirst()) {
                ContactItem me = new ContactItem(c.getLong(0), c.getString(1), c.getString(2), false);
                me.isProfile = true;
                return me;
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.close();
        }
        return null;
    }

    public static Bitmap loadPhoto(Context ctx, ContactItem item) {
        if (!item.isProfile) return loadContactPhoto(ctx, item.id);
        InputStream in = null;
        try {
            in = ContactsContract.Contacts.openContactPhotoInputStream(
                    ctx.getContentResolver(), ContactsContract.Profile.CONTENT_URI, true);
            if (in != null) return BitmapFactory.decodeStream(in);
        } catch (Throwable ignored) {
        } finally {
            try { if (in != null) in.close(); } catch (Throwable ignored) {}
        }
        return null;
    }

    // --- Async avatar loading so long contact lists open instantly ---
    private static final ThreadPoolExecutor sPool = new ThreadPoolExecutor(
            2, 2, 30L, TimeUnit.SECONDS, new LinkedBlockingDeque<Runnable>() {
                @Override public boolean offer(Runnable r) { return offerFirst(r); }
            });
    private static final Handler sMain = new Handler(Looper.getMainLooper());
    private static final Object NO_PHOTO = new Object();
    private static final LruCache<String, Object> sPhotoCache = new LruCache<String, Object>(300);

    /** Clears cached avatars (after edits / photo changes). */
    public static void clearPhotoCache() {
        sPhotoCache.evictAll();
    }

    /**
     * Loads the contact's photo into target off the UI thread. If the contact has a photo it
     * is added on top of the (already visible) initial-letter tile.
     */
    public static void loadPhotoAsync(final Context ctx, final ContactItem item, final ImageView target) {
        final String key = (item.isProfile ? "me:" : "c:") + item.id;
        target.setTag(key);
        Object cached = sPhotoCache.get(key);
        if (cached != null) {
            target.setImageBitmap(cached instanceof Bitmap ? (Bitmap) cached : null);
            return;
        }
        target.setImageDrawable(null);
        final Context app = ctx.getApplicationContext();
        sPool.execute(new Runnable() {
            @Override
            public void run() {
                if (!key.equals(target.getTag())) return;
                final Bitmap bmp = loadPhoto(app, item);
                sPhotoCache.put(key, bmp != null ? bmp : NO_PHOTO);
                sMain.post(new Runnable() {
                    @Override
                    public void run() {
                        if (key.equals(target.getTag())) target.setImageBitmap(bmp);
                    }
                });
            }
        });
    }

    public static Bitmap loadContactPhoto(Context ctx, long contactId) {
        InputStream in = null;
        try {
            Uri uri = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_URI, String.valueOf(contactId));
            in = ContactsContract.Contacts.openContactPhotoInputStream(ctx.getContentResolver(), uri, true);
            if (in != null) return BitmapFactory.decodeStream(in);
        } catch (Throwable ignored) {
        } finally {
            try { if (in != null) in.close(); } catch (Throwable ignored) {}
        }
        return null;
    }

    public static boolean addContact(Context ctx, String name, String phone, String email, String note) {
        ArrayList<ContentProviderOperation> ops = new ArrayList<ContentProviderOperation>();
        ops.add(ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null)
                .build());

        if (name != null && name.trim().length() > 0) {
            ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, name.trim())
                    .build());
        }
        if (phone != null && phone.trim().length() > 0) {
            ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, phone.trim())
                    .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE)
                    .build());
        }
        if (email != null && email.trim().length() > 0) {
            ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.Email.ADDRESS, email.trim())
                    .withValue(ContactsContract.CommonDataKinds.Email.TYPE, ContactsContract.CommonDataKinds.Email.TYPE_HOME)
                    .build());
        }
        if (note != null && note.trim().length() > 0) {
            ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.Note.NOTE, note.trim())
                    .build());
        }
        try {
            ctx.getContentResolver().applyBatch(ContactsContract.AUTHORITY, ops);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static void setStarred(Context ctx, long contactId, boolean starred) {
        try {
            ContentValues cv = new ContentValues();
            cv.put(ContactsContract.Contacts.STARRED, starred ? 1 : 0);
            ctx.getContentResolver().update(
                    Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_URI, String.valueOf(contactId)),
                    cv, null, null);
        } catch (Throwable ignored) {}
    }

    public static boolean deleteContact(Context ctx, ContactItem item) {
        try {
            Uri uri = ContactsContract.Contacts.getLookupUri(item.id, item.lookupKey);
            if (uri == null) {
                uri = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_URI, String.valueOf(item.id));
            }
            return ctx.getContentResolver().delete(uri, null, null) > 0;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Creates the device owner's "me" profile (ContactsContract.Profile, Android 4.0+). */
    public static boolean createProfile(Context ctx, String name, String phone, String email, String note) {
        ArrayList<ContentProviderOperation> ops = new ArrayList<ContentProviderOperation>();
        ops.add(ContentProviderOperation.newInsert(ContactsContract.Profile.CONTENT_RAW_CONTACTS_URI)
                .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null)
                .build());
        addDataInsert(ops, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE,
                ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, name, -1);
        addDataInsert(ops, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE,
                ContactsContract.CommonDataKinds.Phone.NUMBER, phone,
                ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE);
        addDataInsert(ops, ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE,
                ContactsContract.CommonDataKinds.Email.ADDRESS, email,
                ContactsContract.CommonDataKinds.Email.TYPE_HOME);
        addDataInsert(ops, ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE,
                ContactsContract.CommonDataKinds.Note.NOTE, note, -1);
        try {
            ctx.getContentResolver().applyBatch(ContactsContract.AUTHORITY, ops);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static void addDataInsert(ArrayList<ContentProviderOperation> ops, String mime,
            String column, String value, int type) {
        if (value == null || value.trim().length() == 0) return;
        ContentProviderOperation.Builder b = ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(ContactsContract.Data.MIMETYPE, mime)
                .withValue(column, value.trim());
        if (type >= 0) b.withValue(ContactsContract.Data.DATA2, type);
        ops.add(b.build());
    }

    /**
     * Edits a contact (or the "me" profile): updates the first name / phone / email / note
     * row, inserts rows that don't exist yet and removes rows that were cleared.
     */
    public static boolean updateContact(Context ctx, ContactItem item, String name, String phone,
            String email, String note) {
        long rawId = -1;
        Cursor rc = null;
        try {
            Uri rawUri = item.isProfile ? ContactsContract.Profile.CONTENT_RAW_CONTACTS_URI
                    : ContactsContract.RawContacts.CONTENT_URI;
            rc = ctx.getContentResolver().query(rawUri,
                    new String[] { ContactsContract.RawContacts._ID },
                    item.isProfile ? null : ContactsContract.RawContacts.CONTACT_ID + "=?",
                    item.isProfile ? null : new String[] { String.valueOf(item.id) }, null);
            if (rc != null && rc.moveToFirst()) rawId = rc.getLong(0);
        } catch (Throwable ignored) {
        } finally {
            if (rc != null) rc.close();
        }
        if (rawId < 0) return false;

        ArrayList<ContentProviderOperation> ops = new ArrayList<ContentProviderOperation>();
        upsert(ctx, ops, item, rawId, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE,
                ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, name, -1);
        upsert(ctx, ops, item, rawId, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE,
                ContactsContract.CommonDataKinds.Phone.NUMBER, phone,
                ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE);
        upsert(ctx, ops, item, rawId, ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE,
                ContactsContract.CommonDataKinds.Email.ADDRESS, email,
                ContactsContract.CommonDataKinds.Email.TYPE_HOME);
        upsert(ctx, ops, item, rawId, ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE,
                ContactsContract.CommonDataKinds.Note.NOTE, note, -1);
        if (ops.isEmpty()) return true;
        try {
            ctx.getContentResolver().applyBatch(ContactsContract.AUTHORITY, ops);
            clearPhotoCache();
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static void upsert(Context ctx, ArrayList<ContentProviderOperation> ops, ContactItem item,
            long rawId, String mime, String column, String value, int type) {
        long dataId = -1;
        String current = null;
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(dataDirFor(item),
                    new String[] { ContactsContract.Data._ID, ContactsContract.Data.DATA1 },
                    ContactsContract.Data.MIMETYPE + "=?", new String[] { mime }, null);
            if (c != null && c.moveToFirst()) {
                dataId = c.getLong(0);
                current = c.getString(1);
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.close();
        }
        String v = value != null ? value.trim() : "";
        if (dataId >= 0) {
            Uri rowUri = ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, dataId);
            if (v.length() == 0) {
                ops.add(ContentProviderOperation.newDelete(rowUri).build());
            } else if (!v.equals(current)) {
                ContentProviderOperation.Builder b = ContentProviderOperation.newUpdate(rowUri).withValue(column, v);
                if (ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE.equals(mime)) {
                    // Clear the structured parts so the provider re-derives them from the new name.
                    b.withValue(ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME, null)
                     .withValue(ContactsContract.CommonDataKinds.StructuredName.FAMILY_NAME, null)
                     .withValue(ContactsContract.CommonDataKinds.StructuredName.MIDDLE_NAME, null)
                     .withValue(ContactsContract.CommonDataKinds.StructuredName.PREFIX, null)
                     .withValue(ContactsContract.CommonDataKinds.StructuredName.SUFFIX, null);
                }
                ops.add(b.build());
            }
        } else if (v.length() > 0) {
            ContentProviderOperation.Builder b = ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValue(ContactsContract.Data.RAW_CONTACT_ID, rawId)
                    .withValue(ContactsContract.Data.MIMETYPE, mime)
                    .withValue(column, v);
            if (type >= 0) b.withValue(ContactsContract.Data.DATA2, type);
            ops.add(b.build());
        }
    }
}
