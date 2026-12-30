package com.scope.camera;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.Locale;

/** Modal sheet showing recent GitHub Beta & Stable release notes with channel filtering. */
final class ReleaseNotesDialog {
    private static final int ACCENT = 0xffd7b574;

    private final JobState job = new JobState();
    private Dialog dialog;

    void show(Activity activity, boolean hapticsEnabled) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        if (hapticsEnabled) {
            activity.getWindow().getDecorView().performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        }
        if (dialog != null && dialog.isShowing()) {
            try { dialog.dismiss(); } catch (Exception ignored) {}
        }

        FrameLayout scrim = new FrameLayout(activity);
        LinearLayout sheet = new LinearLayout(activity);
        Dialog modal = UiKit.createModalCardDialog(activity, scrim, sheet, 460, 0.94f);
        scrim.setBackgroundColor(0x88000000);
        dialog = modal;
        modal.setOnDismissListener(d -> {
            job.cancel();
            if (dialog == modal) {
                dialog = null;
            }
        });

        TextView header = text(activity, "RECENT RELEASE NOTES", 12, ACCENT, true);
        header.setLetterSpacing(.14f);
        sheet.addView(header);

        String installedVer = AppUpdateManager.getAppVersionName(activity);
        int installedCode = AppUpdateManager.getAppVersionCode(activity);
        TextView installedSubtitle = text(activity,
                "Installed: Lika Lens v" + installedVer + " (Build " + installedCode + ")",
                8.5f, 0xff8d9892, false);
        installedSubtitle.setPadding(0, dp(activity, 4), 0, dp(activity, 10));
        sheet.addView(installedSubtitle);

        LinearLayout filterBar = new LinearLayout(activity);
        filterBar.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams filterBarLp = new LinearLayout.LayoutParams(-1, -2);
        filterBarLp.bottomMargin = dp(activity, 10);
        sheet.addView(filterBar, filterBarLp);

        TextView statusView = text(activity, "Loading recent releases from GitHub…", 8.5f, 0xff9aa59f, false);
        statusView.setPadding(0, 0, 0, dp(activity, 6));
        sheet.addView(statusView);

        ProgressBar spinner = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        spinner.setIndeterminate(true);
        spinner.setIndeterminateTintList(ColorStateList.valueOf(ACCENT));
        LinearLayout.LayoutParams spinnerLp = new LinearLayout.LayoutParams(-1, dp(activity, 6));
        spinnerLp.bottomMargin = dp(activity, 8);
        sheet.addView(spinner, spinnerLp);

        ScrollView scrollView = new ScrollView(activity);
        scrollView.setVerticalScrollBarEnabled(true);
        LinearLayout listContainer = new LinearLayout(activity);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        scrollView.addView(listContainer, new FrameLayout.LayoutParams(-1, -2));

        int screenH = activity.getResources().getDisplayMetrics().heightPixels;
        int listHeight = Math.max(dp(activity, 260), Math.min(dp(activity, 460), Math.round(screenH * 0.54f)));
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(-1, listHeight);
        scrollLp.bottomMargin = dp(activity, 14);
        sheet.addView(scrollView, scrollLp);

        TextView closeBtn = pill(activity, "CLOSE", false);
        closeBtn.setGravity(Gravity.CENTER);
        closeBtn.setOnClickListener(v -> modal.dismiss());
        sheet.addView(closeBtn, new LinearLayout.LayoutParams(-1, dp(activity, 38)));
        modal.show();

        final String[] selectedFilter = {"ALL"};
        @SuppressWarnings("unchecked")
        final List<AppUpdateManager.UpdateInfo>[] loadedHolder = new List[]{null};
        final boolean[] offlineHolder = {false};

        Runnable renderList = new Runnable() {
            @Override
            public void run() {
                filterBar.removeAllViews();
                String[] filters = {"ALL", "BETA", "STABLE"};
                for (int i = 0; i < filters.length; i++) {
                    final String filter = filters[i];
                    TextView chip = pill(activity, filter, filter.equals(selectedFilter[0]));
                    chip.setGravity(Gravity.CENTER);
                    LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(0, dp(activity, 30), 1f);
                    if (i > 0) chipLp.leftMargin = dp(activity, 6);
                    filterBar.addView(chip, chipLp);
                    chip.setOnClickListener(v -> {
                        if (hapticsEnabled) {
                            chip.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                        }
                        selectedFilter[0] = filter;
                        this.run();
                    });
                }

                listContainer.removeAllViews();
                List<AppUpdateManager.UpdateInfo> all = loadedHolder[0];
                if (all == null) return;

                String normalizedInstalled = normalizeTag(installedVer);
                int shownCount = 0;
                for (AppUpdateManager.UpdateInfo rel : all) {
                    if ("BETA".equals(selectedFilter[0]) && !rel.isBeta) continue;
                    if ("STABLE".equals(selectedFilter[0]) && rel.isBeta) continue;
                    shownCount++;

                    boolean isInstalled = normalizeTag(rel.tagName).equals(normalizedInstalled);
                    boolean isNewer = AppUpdateManager.isNewerVersion(rel.tagName, installedVer, installedCode);

                    LinearLayout card = new LinearLayout(activity);
                    card.setOrientation(LinearLayout.VERTICAL);
                    card.setBackground(round(activity, 0xff14191a, 12, isInstalled ? ACCENT : 0xff262e30, dp(activity, 1)));
                    card.setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10));

                    LinearLayout topRow = new LinearLayout(activity);
                    topRow.setOrientation(LinearLayout.HORIZONTAL);
                    topRow.setGravity(Gravity.CENTER_VERTICAL);

                    TextView tagView = text(activity, rel.tagName, 10.5f, 0xfff0f2eb, true);
                    topRow.addView(tagView, new LinearLayout.LayoutParams(-2, -2));

                    TextView channelBadge = text(activity, rel.isBeta ? "BETA" : "STABLE", 7.5f,
                            rel.isBeta ? 0xffdfb56f : 0xff9ec7ad, true);
                    channelBadge.setBackground(round(activity, rel.isBeta ? 0x26dfb56f : 0x269ec7ad, 6,
                            rel.isBeta ? 0x55dfb56f : 0x559ec7ad, dp(activity, 1)));
                    channelBadge.setPadding(dp(activity, 6), dp(activity, 2), dp(activity, 6), dp(activity, 2));
                    LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(-2, -2);
                    cbLp.leftMargin = dp(activity, 6);
                    topRow.addView(channelBadge, cbLp);

                    if (isInstalled || isNewer) {
                        TextView stateBadge = text(activity, isInstalled ? "INSTALLED" : "NEW", 7.5f,
                                isInstalled ? 0xff0b0d0e : ACCENT, true);
                        stateBadge.setBackground(round(activity, isInstalled ? ACCENT : 0x26d7b574, 6,
                                isInstalled ? ACCENT : 0x88d7b574, dp(activity, 1)));
                        stateBadge.setPadding(dp(activity, 6), dp(activity, 2), dp(activity, 6), dp(activity, 2));
                        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(-2, -2);
                        sbLp.leftMargin = dp(activity, 6);
                        topRow.addView(stateBadge, sbLp);
                    }

                    View spacer = new View(activity);
                    topRow.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

                    String dateStr = formatReleaseDate(rel.publishedAt);
                    if (!dateStr.isEmpty()) {
                        TextView dateView = text(activity, dateStr, 8, 0xff89948e, false);
                        topRow.addView(dateView);
                    }
                    card.addView(topRow);

                    if (rel.title != null && !rel.title.trim().isEmpty()
                            && !normalizeTag(rel.title).equals(normalizeTag(rel.tagName))) {
                        TextView titleView = text(activity, rel.title.trim(), 9.5f, ACCENT, true);
                        titleView.setPadding(0, dp(activity, 5), 0, 0);
                        card.addView(titleView);
                    }

                    TextView notesView = text(activity, AppUpdateManager.formatReleaseNotes(rel.changelog).toString(),
                            9.5f, 0xffd8ded7, false);
                    notesView.setLineSpacing(dp(activity, 3), 1.2f);
                    notesView.setPadding(0, dp(activity, 6), 0, 0);
                    card.addView(notesView);

                    if (isNewer && rel.apkDownloadUrl != null && !rel.apkDownloadUrl.isEmpty()) {
                        TextView installChip = pill(activity, "INSTALL " + rel.tagName, true);
                        installChip.setGravity(Gravity.CENTER);
                        LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(-2, dp(activity, 30));
                        icLp.gravity = Gravity.END;
                        icLp.topMargin = dp(activity, 8);
                        card.addView(installChip, icLp);
                        installChip.setOnClickListener(v -> {
                            modal.dismiss();
                            AppUpdateManager.showUpdateDialog(activity, rel);
                        });
                    }

                    LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(-1, -2);
                    cardLp.bottomMargin = dp(activity, 8);
                    listContainer.addView(card, cardLp);
                }

                if (shownCount == 0) {
                    TextView empty = text(activity, "No " + selectedFilter[0].toLowerCase(Locale.US)
                                    + " releases in the recent feed.",
                            9.5f, 0xff8d9892, false);
                    empty.setPadding(dp(activity, 8), dp(activity, 18), dp(activity, 8), dp(activity, 18));
                    empty.setGravity(Gravity.CENTER);
                    listContainer.addView(empty, new LinearLayout.LayoutParams(-1, -2));
                }

                statusView.setText((offlineHolder[0] ? "Cached offline · " : "")
                        + "Showing " + shownCount + (shownCount == 1 ? " release" : " releases"));
            }
        };
        renderList.run();

        final long ticket = job.begin(JobState.Phase.LOADING);
        AppUpdateManager.fetchRecentReleases(activity, 15, new AppUpdateManager.RecentReleasesCallback() {
            @Override
            public void onLoaded(List<AppUpdateManager.UpdateInfo> releases, boolean offlineFallback) {
                if (!job.accepts(ticket) || activity.isFinishing() || activity.isDestroyed() || !modal.isShowing()) return;
                job.move(ticket, JobState.Phase.READY);
                spinner.setVisibility(View.GONE);
                loadedHolder[0] = releases;
                offlineHolder[0] = offlineFallback;
                renderList.run();
                scrollView.post(() -> scrollView.scrollTo(0, 0));
            }

            @Override
            public void onError(String message) {
                if (!job.accepts(ticket) || activity.isFinishing() || activity.isDestroyed() || !modal.isShowing()) return;
                job.move(ticket, JobState.Phase.FAILED);
                spinner.setVisibility(View.GONE);
                statusView.setText("Could not load release notes: " + message);
                statusView.setTextColor(0xffe07b6b);
            }
        });
    }

    void close() {
        job.close();
        if (dialog != null && dialog.isShowing()) {
            try { dialog.dismiss(); } catch (Exception ignored) {}
        }
        dialog = null;
    }

    private static String formatReleaseDate(String isoTimestamp) {
        if (isoTimestamp == null || isoTimestamp.length() < 10) return "";
        return isoTimestamp.substring(0, 10);
    }

    private static String normalizeTag(String tag) {
        if (tag == null) return "";
        String t = tag.trim().toLowerCase(Locale.US);
        return t.startsWith("v") ? t.substring(1) : t;
    }

    private static TextView text(Activity activity, String value, float sp, int color, boolean bold) {
        TextView view = new TextView(activity);
        view.setText(value);
        view.setTextSize(sp);
        view.setTextColor(color);
        view.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        return view;
    }

    private static TextView pill(Activity activity, String label, boolean accent) {
        TextView v = text(activity, label, 8.5f, accent ? 0xff0b0d0e : 0xffe6eae4, true);
        v.setGravity(Gravity.CENTER);
        v.setLetterSpacing(.08f);
        v.setBackground(round(activity, accent ? ACCENT : 0xff161b1c, 16, accent ? ACCENT : 0xff2c3334, dp(activity, 1)));
        return v;
    }

    private static GradientDrawable round(Activity activity, int fill, int radiusDp, int stroke, int strokePx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(activity, radiusDp));
        if (strokePx > 0) d.setStroke(strokePx, stroke);
        return d;
    }

    private static int dp(Activity activity, int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
