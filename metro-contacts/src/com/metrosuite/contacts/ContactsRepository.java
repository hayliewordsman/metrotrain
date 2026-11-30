package com.metrosuite.contacts;

import android.content.ContentProviderOperation;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.provider.ContactsContract;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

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

    public static void populateDetails(Context ctx, ContactItem item) {
        item.phones.clear();
        item.emails.clear();
        item.note = "";
        String idStr = String.valueOf(item.id);

        Cursor p = null;
        try {
            p = ctx.getContentResolver().query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    new String[] { ContactsContract.CommonDataKinds.Phone.NUMBER },
                    ContactsContract.CommonDataKinds.Phone.CONTACT_ID + "=?",
                    new String[] { idStr }, null);
            if (p != null) {
                while (p.moveToNext()) {
                    String num = p.getString(0);
                    if (num != null && !item.phones.contains(num)) item.phones.add(num);
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (p != null) p.close();
        }

        Cursor e = null;
        try {
            e = ctx.getContentResolver().query(
                    ContactsContract.CommonDataKinds.Email.CONTENT_URI,
                    new String[] { ContactsContract.CommonDataKinds.Email.ADDRESS },
                    ContactsContract.CommonDataKinds.Email.CONTACT_ID + "=?",
                    new String[] { idStr }, null);
            if (e != null) {
                while (e.moveToNext()) {
                    String addr = e.getString(0);
                    if (addr != null && !item.emails.contains(addr)) item.emails.add(addr);
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (e != null) e.close();
        }

        Cursor n = null;
        try {
            n = ctx.getContentResolver().query(
                    ContactsContract.Data.CONTENT_URI,
                    new String[] { ContactsContract.CommonDataKinds.Note.NOTE },
                    ContactsContract.Data.CONTACT_ID + "=? AND " + ContactsContract.Data.MIMETYPE + "=?",
                    new String[] { idStr, ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE }, null);
            if (n != null && n.moveToFirst()) {
                String txt = n.getString(0);
                if (txt != null) item.note = txt;
            }
        } catch (Throwable ignored) {
        } finally {
            if (n != null) n.close();
        }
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
}
