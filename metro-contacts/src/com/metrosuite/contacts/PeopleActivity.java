package com.metrosuite.contacts;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.metrosuite.theme.MetroFonts;
import com.metrosuite.theme.MetroTheme;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Metro People / Contacts Hub for Android 4.2.2 (API 17):
 * - Portrait: Windows Phone 8 People Hub (all | favorites pivot, A-Z accent squares + 4-col Jump Grid, Contact Card)
 * - Landscape: Windows 8 People App (two-pane directory + full Contact Card with quick Call / SMS / Email)
 * - Uses Zanfardino Sans Light & shared 20 WP8 accent colour schemes + Dark/Light themes
 */
public class PeopleActivity extends Activity {

    private List<ContactsRepository.ContactItem> allContacts = new ArrayList<ContactsRepository.ContactItem>();
    private ContactsRepository.ContactItem selectedContact = null;
    /** The device owner's "me" card (null until a profile is set up). */
    private ContactsRepository.ContactItem meContact = null;
    private boolean favoritesOnly = false;
    private String searchQuery = "";

    private LinearLayout listContainer;
    private ScrollView listScroll;
    private LinearLayout detailPane;
    private FrameLayout jumpOverlay;
    private TextView tabAll, tabFavs;
    private final Map<Character, View> sectionHeaders = new HashMap<Character, View>();

    private final BroadcastReceiver themeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            buildUi();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        allContacts = ContactsRepository.loadContacts(this);
        meContact = ContactsRepository.loadProfile(this);
        buildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        registerReceiver(themeReceiver, new IntentFilter(ContactsThemeReceiver.ACTION_CONTACTS_REFRESH));
        reloadAndRebuild();
    }

    @Override
    protected void onPause() {
        super.onPause();
        try { unregisterReceiver(themeReceiver); } catch (Throwable ignored) {}
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        buildUi();
    }

    @Override
    public void onBackPressed() {
        if (jumpOverlay != null && jumpOverlay.getVisibility() == View.VISIBLE) {
            jumpOverlay.setVisibility(View.GONE);
            return;
        }
        if (!isLandscape() && selectedContact != null) {
            selectedContact = null;
            buildUi();
            return;
        }
        super.onBackPressed();
    }

    private void reloadAndRebuild() {
        long prevId = selectedContact != null ? selectedContact.id : -1L;
        boolean prevWasMe = selectedContact != null && selectedContact.isProfile;
        allContacts = ContactsRepository.loadContacts(this);
        meContact = ContactsRepository.loadProfile(this);
        selectedContact = null;
        if (prevWasMe) {
            selectedContact = meContact;
        } else if (prevId >= 0) {
            for (ContactsRepository.ContactItem c : allContacts) {
                if (c.id == prevId) {
                    selectedContact = c;
                    break;
                }
            }
        }
        buildUi();
    }

    private boolean isLandscape() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        return getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE
                || dm.widthPixels > dm.heightPixels;
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private void buildUi() {
        final boolean landscape = isLandscape();
        final int bg = MetroTheme.getBackgroundColor(this);
        final int surface = MetroTheme.getSurfaceColor(this);
        final int fg = MetroTheme.getPrimaryTextColor(this);
        final int fgSub = MetroTheme.getSecondaryTextColor(this);
        final int accent = MetroTheme.getAccentColor(this);
        final int onAccent = MetroTheme.contrastTextColor(accent);

        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(bg);

        // Portrait single-pane contact card view
        if (!landscape && selectedContact != null) {
            ScrollView sv = new ScrollView(this);
            sv.setBackgroundColor(bg);
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(18), dp(14), dp(18), dp(28));
            sv.addView(card);
            renderContactDetail(card, selectedContact, true);
            frame.addView(sv);
            setContentView(frame);
            return;
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(12), dp(16), dp(10));

        // Top Bar
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView hdr = makeText("PEOPLE", 13, accent);
        hdr.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(hdr);

        TextView addBtn = makeText("+ new", 15, onAccent);
        addBtn.setBackgroundColor(accent);
        addBtn.setPadding(dp(12), dp(6), dp(12), dp(6));
        addBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showContactEditor(null, false); }
        });
        top.addView(addBtn);

        TextView themeBtn = makeText("theme", 15, fgSub);
        themeBtn.setPadding(dp(12), dp(6), dp(4), dp(6));
        themeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(PeopleActivity.this, ContactsSettingsActivity.class));
            }
        });
        top.addView(themeBtn);
        root.addView(top);

        // WP8 Pivot Tabs
        LinearLayout pivot = new LinearLayout(this);
        pivot.setOrientation(LinearLayout.HORIZONTAL);
        pivot.setPadding(0, dp(2), 0, dp(8));
        tabAll = makeText("all", 28, !favoritesOnly ? fg : MetroTheme.withAlpha(fg, 95));
        tabAll.setPadding(0, 0, dp(24), 0);
        tabAll.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { favoritesOnly = false; buildUi(); }
        });
        tabFavs = makeText("favorites", 28, favoritesOnly ? fg : MetroTheme.withAlpha(fg, 95));
        tabFavs.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { favoritesOnly = true; buildUi(); }
        });
        pivot.addView(tabAll);
        pivot.addView(tabFavs);
        root.addView(pivot);

        // Search box
        EditText search = new EditText(this);
        search.setHint("search people");
        search.setText(searchQuery);
        search.setSingleLine(true);
        search.setTextColor(fg);
        search.setHintTextColor(fgSub);
        search.setTypeface(MetroFonts.light(this));
        search.setBackgroundColor(surface);
        search.setPadding(dp(12), dp(8), dp(12), dp(8));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.bottomMargin = dp(10);
        search.setLayoutParams(slp);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override
            public void afterTextChanged(Editable s) {
                searchQuery = s != null ? s.toString().trim() : "";
                populateList();
            }
        });
        root.addView(search);

        // Body: single-pane in Portrait, two-pane Windows 8 master-detail in Landscape
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(landscape ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        body.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        listScroll = new ScrollView(this);
        listContainer = new LinearLayout(this);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        listScroll.addView(listContainer);

        if (landscape) {
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.9f);
            llp.rightMargin = dp(16);
            listScroll.setLayoutParams(llp);
            body.addView(listScroll);

            ScrollView detailScroll = new ScrollView(this);
            detailScroll.setBackgroundColor(surface);
            detailScroll.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.15f));
            detailPane = new LinearLayout(this);
            detailPane.setOrientation(LinearLayout.VERTICAL);
            detailPane.setPadding(dp(20), dp(18), dp(20), dp(24));
            detailScroll.addView(detailPane);
            body.addView(detailScroll);

            if (selectedContact == null && !allContacts.isEmpty()) {
                selectedContact = allContacts.get(0);
            }
            if (selectedContact != null) {
                renderContactDetail(detailPane, selectedContact, false);
            } else {
                detailPane.addView(makeText("Select a contact or tap '+ new' to create one.", 17, fgSub));
            }
        } else {
            detailPane = null;
            body.addView(listScroll, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        root.addView(body);
        frame.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        jumpOverlay = buildJumpGridOverlay();
        jumpOverlay.setVisibility(View.GONE);
        frame.addView(jumpOverlay);

        setContentView(frame);
        populateList();
    }

    private void populateList() {
        if (listContainer == null) return;
        listContainer.removeAllViews();
        sectionHeaders.clear();

        int accent = MetroTheme.getAccentColor(this);
        int onAccent = MetroTheme.contrastTextColor(accent);
        int fg = MetroTheme.getPrimaryTextColor(this);
        int fgSub = MetroTheme.getSecondaryTextColor(this);
        String q = searchQuery.toLowerCase(Locale.getDefault());

        List<ContactsRepository.ContactItem> filtered = new ArrayList<ContactsRepository.ContactItem>();
        for (ContactsRepository.ContactItem c : allContacts) {
            if (favoritesOnly && !c.starred) continue;
            if (q.length() > 0 && !c.displayName.toLowerCase(Locale.getDefault()).contains(q)) continue;
            filtered.add(c);
        }

        if (!favoritesOnly && q.length() == 0) {
            listContainer.addView(buildMeCardRow(accent, onAccent, fg, fgSub));
        }

        if (filtered.isEmpty()) {
            listContainer.addView(makeText(
                    favoritesOnly ? "No favorite contacts yet." : "No contacts found. Tap '+ new' to add one.",
                    16, fgSub));
            return;
        }

        char lastSec = 0;
        for (final ContactsRepository.ContactItem item : filtered) {
            if (q.length() == 0 && item.section != lastSec) {
                lastSec = item.section;
                TextView sq = makeText(String.valueOf(lastSec), 20, onAccent);
                sq.setBackgroundColor(accent);
                sq.setGravity(Gravity.LEFT | Gravity.BOTTOM);
                sq.setPadding(dp(8), dp(2), dp(6), dp(4));
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(40), dp(40));
                slp.topMargin = dp(12);
                slp.bottomMargin = dp(6);
                sq.setLayoutParams(slp);
                sq.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (jumpOverlay != null) jumpOverlay.setVisibility(View.VISIBLE);
                    }
                });
                sectionHeaders.put(lastSec, sq);
                listContainer.addView(sq);
            }

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(4), dp(7), dp(4), dp(7));
            if (selectedContact != null && selectedContact.id == item.id && isLandscape()) {
                row.setBackgroundColor(MetroTheme.withAlpha(accent, 55));
            }

            // Square WP8 People avatar tile
            FrameLayout av = new FrameLayout(this);
            av.setBackgroundColor(accent);
            LinearLayout.LayoutParams avLp = new LinearLayout.LayoutParams(dp(44), dp(44));
            avLp.rightMargin = dp(12);
            av.setLayoutParams(avLp);
            fillAvatar(av, item, 20, onAccent);
            row.addView(av);

            TextView name = makeText(item.displayName + (item.starred ? "  (fav)" : ""), 19, fg);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(name);

            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selectedContact = item;
                    if (isLandscape() && detailPane != null) {
                        detailPane.removeAllViews();
                        renderContactDetail(detailPane, item, false);
                        populateList();
                    } else {
                        buildUi();
                    }
                }
            });
            listContainer.addView(row);
        }
    }

    private void renderContactDetail(LinearLayout container, final ContactsRepository.ContactItem item, boolean showBack) {
        ContactsRepository.populateDetails(this, item);
        int accent = MetroTheme.getAccentColor(this);
        int onAccent = MetroTheme.contrastTextColor(accent);
        int surface = MetroTheme.getElevatedSurfaceColor(this);
        int fg = MetroTheme.getPrimaryTextColor(this);
        int fgSub = MetroTheme.getSecondaryTextColor(this);

        if (showBack) {
            TextView back = makeText("< people", 16, accent);
            back.setPadding(0, 0, 0, dp(12));
            back.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { selectedContact = null; buildUi(); }
            });
            container.addView(back);
        }

        // Hero Metro Avatar + Name
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.HORIZONTAL);
        hero.setGravity(Gravity.CENTER_VERTICAL);
        hero.setPadding(0, 0, 0, dp(18));

        FrameLayout av = new FrameLayout(this);
        av.setBackgroundColor(accent);
        LinearLayout.LayoutParams avLp = new LinearLayout.LayoutParams(dp(86), dp(86));
        avLp.rightMargin = dp(16);
        av.setLayoutParams(avLp);
        fillAvatar(av, item, 38, onAccent);
        hero.addView(av);

        LinearLayout nameCol = new LinearLayout(this);
        nameCol.setOrientation(LinearLayout.VERTICAL);
        if (item.isProfile) nameCol.addView(makeText("ME", 12, accent));
        nameCol.addView(makeText(item.displayName, 28, fg));
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, dp(6), 0, dp(4));
        if (!item.isProfile) {
            TextView starBtn = makeText(item.starred ? "remove favorite" : "add to favorites", 14, accent);
            starBtn.setPadding(0, 0, dp(18), 0);
            starBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    ContactsRepository.setStarred(PeopleActivity.this, item.id, !item.starred);
                    reloadAndRebuild();
                }
            });
            actions.addView(starBtn);
        }
        TextView editBtn = makeText("edit", 14, accent);
        editBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showContactEditor(item, item.isProfile); }
        });
        actions.addView(editBtn);
        nameCol.addView(actions);
        hero.addView(nameCol);
        container.addView(hero);

        // Phone numbers with 1-tap Call & SMS Metro tiles
        if (!item.phones.isEmpty()) {
            container.addView(makeText("PHONE", 12, fgSub));
            for (final String num : item.phones) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(0, dp(6), 0, dp(10));

                TextView numTv = makeText(num, 20, fg);
                numTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                row.addView(numTv);

                TextView callBtn = makeFlatBtn("call", accent, onAccent);
                callBtn.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        try { startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + num))); } catch (Throwable ignored) {}
                    }
                });
                row.addView(callBtn);

                View gap = new View(this);
                gap.setLayoutParams(new LinearLayout.LayoutParams(dp(8), 1));
                row.addView(gap);

                TextView smsBtn = makeFlatBtn("text", surface, fg);
                smsBtn.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        try { startActivity(new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + num))); } catch (Throwable ignored) {}
                    }
                });
                row.addView(smsBtn);
                container.addView(row);
            }
        }

        // Email addresses
        if (!item.emails.isEmpty()) {
            TextView eh = makeText("EMAIL", 12, fgSub);
            eh.setPadding(0, dp(8), 0, dp(4));
            container.addView(eh);
            for (final String em : item.emails) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(0, dp(4), 0, dp(8));
                TextView emTv = makeText(em, 18, fg);
                emTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                row.addView(emTv);
                TextView mailBtn = makeFlatBtn("email", accent, onAccent);
                mailBtn.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        try { startActivity(new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + em))); } catch (Throwable ignored) {}
                    }
                });
                row.addView(mailBtn);
                container.addView(row);
            }
        }

        if (item.note != null && item.note.length() > 0) {
            TextView nh = makeText("NOTES", 12, fgSub);
            nh.setPadding(0, dp(10), 0, dp(4));
            container.addView(nh);
            container.addView(makeText(item.note, 15, fg));
        }

        if (item.isProfile) return;

        // Delete button
        TextView del = makeFlatBtn("delete contact", 0xFFA20025, 0xFFFFFFFF);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = dp(24);
        del.setLayoutParams(dlp);
        del.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new AlertDialog.Builder(PeopleActivity.this)
                        .setTitle("Delete " + item.displayName + "?")
                        .setPositiveButton("Delete", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                ContactsRepository.deleteContact(PeopleActivity.this, item);
                                selectedContact = null;
                                reloadAndRebuild();
                            }
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
            }
        });
        container.addView(del);
    }

    /** Me-card row shown at the top of the "all" list (WP8 People hub "me" tile). */
    private View buildMeCardRow(int accent, int onAccent, int fg, int fgSub) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(4), dp(6), dp(4), dp(10));
        if (meContact != null && selectedContact != null && selectedContact.isProfile && isLandscape()) {
            row.setBackgroundColor(MetroTheme.withAlpha(accent, 55));
        }

        FrameLayout av = new FrameLayout(this);
        av.setBackgroundColor(accent);
        LinearLayout.LayoutParams avLp = new LinearLayout.LayoutParams(dp(64), dp(64));
        avLp.rightMargin = dp(14);
        av.setLayoutParams(avLp);
        if (meContact != null) {
            fillAvatar(av, meContact, 28, onAccent);
        } else {
            TextView plus = makeText("+", 30, onAccent);
            plus.setGravity(Gravity.CENTER);
            av.addView(plus, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        row.addView(av);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(makeText("me", 13, accent));
        TextView nm = makeText(meContact != null ? meContact.displayName : "set up your me card", 22, meContact != null ? fg : fgSub);
        nm.setSingleLine(true);
        nm.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(nm);
        row.addView(col);

        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (meContact == null) {
                    showContactEditor(null, true);
                    return;
                }
                selectedContact = meContact;
                if (isLandscape() && detailPane != null) {
                    detailPane.removeAllViews();
                    renderContactDetail(detailPane, meContact, false);
                    populateList();
                } else {
                    buildUi();
                }
            }
        });
        return row;
    }

    /** Initial-letter tile with the contact photo loaded asynchronously on top of it. */
    private void fillAvatar(FrameLayout av, ContactsRepository.ContactItem item, int initialSp, int onAccent) {
        TextView init = makeText(item.displayName.substring(0, 1).toUpperCase(Locale.getDefault()), initialSp, onAccent);
        init.setGravity(Gravity.CENTER);
        av.addView(init, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        av.addView(iv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ContactsRepository.loadPhotoAsync(this, item, iv);
    }

    /**
     * Add / edit dialog. existing == null creates a new contact (or the me card when
     * profile == true); otherwise the contact (or me card) is edited in place.
     */
    private void showContactEditor(final ContactsRepository.ContactItem existing, final boolean profile) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(18), dp(10), dp(18), dp(6));

        if (existing != null) ContactsRepository.populateDetails(this, existing);

        final EditText nameIn = new EditText(this);
        nameIn.setHint(profile ? "Your Name" : "Full Name");
        nameIn.setTypeface(MetroFonts.light(this));
        nameIn.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PERSON_NAME
                | android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        if (existing != null && !"(No Name)".equals(existing.displayName)) nameIn.setText(existing.displayName);
        form.addView(nameIn);

        final EditText phoneIn = new EditText(this);
        phoneIn.setHint("Phone Number");
        phoneIn.setTypeface(MetroFonts.light(this));
        phoneIn.setInputType(android.text.InputType.TYPE_CLASS_PHONE);
        if (existing != null && !existing.phones.isEmpty()) phoneIn.setText(existing.phones.get(0));
        form.addView(phoneIn);

        final EditText emailIn = new EditText(this);
        emailIn.setHint("Email Address");
        emailIn.setTypeface(MetroFonts.light(this));
        emailIn.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        if (existing != null && !existing.emails.isEmpty()) emailIn.setText(existing.emails.get(0));
        form.addView(emailIn);

        final EditText noteIn = new EditText(this);
        noteIn.setHint("Notes (optional)");
        noteIn.setTypeface(MetroFonts.light(this));
        if (existing != null) noteIn.setText(existing.note);
        form.addView(noteIn);

        String title = existing != null ? (profile ? "Edit Me Card" : "Edit Contact")
                : (profile ? "Set Up Me Card" : "New Contact");
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(form)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String n = nameIn.getText().toString().trim();
                        if (n.length() == 0) {
                            Toast.makeText(PeopleActivity.this, "Enter a name", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        String ph = phoneIn.getText().toString();
                        String em = emailIn.getText().toString();
                        String no = noteIn.getText().toString();
                        boolean ok;
                        if (existing != null) {
                            ok = ContactsRepository.updateContact(PeopleActivity.this, existing, n, ph, em, no);
                        } else if (profile) {
                            ok = ContactsRepository.createProfile(PeopleActivity.this, n, ph, em, no);
                        } else {
                            ok = ContactsRepository.addContact(PeopleActivity.this, n, ph, em, no);
                        }
                        Toast.makeText(PeopleActivity.this, ok ? "Saved" : "Could not save", Toast.LENGTH_SHORT).show();
                        if (ok && profile && existing == null) {
                            meContact = ContactsRepository.loadProfile(PeopleActivity.this);
                            selectedContact = meContact;
                        }
                        reloadAndRebuild();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private FrameLayout buildJumpGridOverlay() {
        FrameLayout overlay = new FrameLayout(this);
        overlay.setBackgroundColor(MetroTheme.withAlpha(MetroTheme.getBackgroundColor(this), 244));
        overlay.setClickable(true);
        overlay.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { v.setVisibility(View.GONE); }
        });

        Set<Character> present = new HashSet<Character>();
        for (ContactsRepository.ContactItem c : allContacts) present.add(c.section);
        int accent = MetroTheme.getAccentColor(this);
        int onAccent = MetroTheme.contrastTextColor(accent);
        int emptyBg = MetroTheme.getSurfaceColor(this);
        int emptyFg = MetroTheme.withAlpha(MetroTheme.getPrimaryTextColor(this), 70);

        ScrollView scroll = new ScrollView(this);
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setPadding(dp(22), dp(26), dp(22), dp(26));
        scroll.addView(grid);

        char[] alphabet = "#abcdefghijklmnopqrstuvwxyz".toCharArray();
        for (int i = 0; i < alphabet.length; i += 4) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(60));
            rlp.bottomMargin = dp(8);
            row.setLayoutParams(rlp);
            for (int c = 0; c < 4; c++) {
                int idx = i + c;
                if (idx < alphabet.length) {
                    final char ch = alphabet[idx];
                    boolean has = present.contains(ch);
                    TextView cell = makeText(String.valueOf(ch), 24, has ? onAccent : emptyFg);
                    cell.setBackgroundColor(has ? accent : emptyBg);
                    cell.setGravity(Gravity.LEFT | Gravity.BOTTOM);
                    cell.setPadding(dp(10), dp(4), dp(6), dp(6));
                    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                    if (c < 3) clp.rightMargin = dp(8);
                    cell.setLayoutParams(clp);
                    if (has) {
                        cell.setOnClickListener(new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                jumpOverlay.setVisibility(View.GONE);
                                final View h = sectionHeaders.get(ch);
                                if (h != null && listScroll != null) {
                                    listScroll.post(new Runnable() {
                                        @Override public void run() { listScroll.smoothScrollTo(0, h.getTop()); }
                                    });
                                }
                            }
                        });
                    }
                    row.addView(cell);
                } else {
                    View sp = new View(this);
                    sp.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
                    row.addView(sp);
                }
            }
            grid.addView(row);
        }
        overlay.addView(scroll);
        return overlay;
    }

    private TextView makeFlatBtn(String text, int bg, int fg) {
        TextView tv = makeText(text, 14, fg);
        tv.setBackgroundColor(bg);
        tv.setPadding(dp(12), dp(8), dp(12), dp(8));
        tv.setGravity(Gravity.CENTER);
        return tv;
    }

    private TextView makeText(String s, int sp, int col) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(col);
        tv.setTypeface(MetroFonts.light(this));
        return tv;
    }
}
