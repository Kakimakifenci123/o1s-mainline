package org.o1s.linuxhelper;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.provider.OpenableColumns;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    // Material 3 dark colour roles, filled in by applyScheme() before any view
    // is built. BG = surface, CARD = surfaceContainer, CARD_HI =
    // surfaceContainerHigh, ACCENT = primary, ACCENT_CONT = primaryContainer.
    private static int BG, CARD, CARD_HI, OUTLINE, TEXT, TEXT2;
    private static int ACCENT, ON_ACCENT, ACCENT_CONT, ON_ACCENT_CONT;
    private static final int OK = 0xFF9CD67D;
    private static final int WARN = 0xFFF2C46B;
    private static final int BAD = 0xFFF2B8B5;

    private static final String[] SCHEME_IDS = {"black", "wallpaper", "blue", "green", "orange"};
    private static final String[] SCHEME_NAMES = {"Black", "Wallpaper colours", "Blue", "Green", "Orange"};

    private static final int PICK_ROOTFS = 1;
    private static final int PICK_KERNEL = 2;
    private static final long KERNEL_MAX = 64L * 1024 * 1024;
    private static final String MARKER = "o1s.dualboot=1";

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());

    private Backend backend;
    private boolean deviceOk;
    private boolean busy;
    private Map<String, String> state = new HashMap<>();

    private TextView chipLinux, chipKernel, chipAccess, banner, logView;
    private TextView infoRom, infoEnc, infoRecovery, infoLinux, infoFree;
    private LinearLayout progressCard;
    private TextView progressText;
    private ProgressBar progressBar;
    private Action aBoot, aInstall, aKernel, aResize, aBackup, aRestore, aRemove;

    /** One tappable action card. */
    private final class Action {
        final LinearLayout card;
        final TextView title, sub;
        final String defaultSub;
        boolean enabled;

        Action(LinearLayout parent, String t, String s, boolean primary, Runnable onTap) {
            card = new LinearLayout(MainActivity.this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(16), dp(14), dp(16), dp(14));
            int fg = primary ? ON_ACCENT_CONT : TEXT;
            card.setBackground(ripple(primary ? round(ACCENT_CONT, 16) : null, fg));
            title = text(t, 16, fg, primary);
            sub = text(s, 14, primary ? (ON_ACCENT_CONT & 0x00FFFFFF) | 0xCC000000 : TEXT2, false);
            defaultSub = s;
            card.addView(title);
            card.addView(sub);
            card.setOnClickListener(v -> {
                if (enabled && !busy) onTap.run();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            if (primary) {
                lp.topMargin = dp(8);
            } else if (parent.getChildCount() > 0) {
                View div = new View(MainActivity.this);
                div.setBackgroundColor(OUTLINE);
                LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-1, dp(1));
                dl.leftMargin = dp(16);
                dl.rightMargin = dp(16);
                parent.addView(div, dl);
            }
            parent.addView(card, lp);
        }

        void set(boolean on, String reason) {
            enabled = on;
            card.setAlpha(on ? 1f : 0.38f);
            sub.setText(on || reason == null ? defaultSub : reason);
        }
    }

    // ------------------------------------------------------------- layout

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics());
    }

    private GradientDrawable round(int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    /** Touch feedback in the Material state-layer style (12% of the content colour). */
    private android.graphics.drawable.RippleDrawable ripple(GradientDrawable content, int fg) {
        GradientDrawable mask = content != null ? null : round(Color.WHITE, 0);
        return new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf((fg & 0x00FFFFFF) | 0x1F000000), content, mask);
    }

    private static int blend(int a, int b, float t) {
        int r = (int) (Color.red(a) + (Color.red(b) - Color.red(a)) * t);
        int g = (int) (Color.green(a) + (Color.green(b) - Color.green(a)) * t);
        int bl = (int) (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t);
        return Color.rgb(r, g, bl);
    }

    /** Sets the colour roles. Black is the default; the others only tint the accent. */
    private void applyScheme(String id) {
        BG = 0xFF000000;
        CARD = 0xFF141414;
        CARD_HI = 0xFF1F1F1F;
        OUTLINE = 0xFF2E2E2E;
        TEXT = 0xFFE6E6E6;
        TEXT2 = 0xFFA8A8A8;
        switch (id) {
            case "wallpaper": {
                android.content.res.Resources r = getResources();
                int n900 = r.getColor(android.R.color.system_neutral1_900, null);
                int n800 = r.getColor(android.R.color.system_neutral1_800, null);
                BG = n900;
                CARD = blend(n900, n800, 0.4f);
                CARD_HI = blend(n900, n800, 0.75f);
                OUTLINE = r.getColor(android.R.color.system_neutral2_700, null);
                TEXT = r.getColor(android.R.color.system_neutral1_100, null);
                TEXT2 = r.getColor(android.R.color.system_neutral2_200, null);
                ACCENT = r.getColor(android.R.color.system_accent1_200, null);
                ON_ACCENT = r.getColor(android.R.color.system_accent1_800, null);
                ACCENT_CONT = r.getColor(android.R.color.system_accent1_700, null);
                ON_ACCENT_CONT = r.getColor(android.R.color.system_accent1_100, null);
                return;
            }
            case "blue":
                ACCENT = 0xFFA8C7FA; ON_ACCENT = 0xFF062E6F; ACCENT_CONT = 0xFF0842A0; ON_ACCENT_CONT = 0xFFD3E3FD;
                return;
            case "green":
                ACCENT = 0xFF8DD99A; ON_ACCENT = 0xFF00391A; ACCENT_CONT = 0xFF005229; ON_ACCENT_CONT = 0xFFA8F5B4;
                return;
            case "orange":
                ACCENT = 0xFFFFB68B; ON_ACCENT = 0xFF522300; ACCENT_CONT = 0xFF743500; ON_ACCENT_CONT = 0xFFFFDBC8;
                return;
            default:
                ACCENT = 0xFFE6E6E6; ON_ACCENT = 0xFF1A1A1A; ACCENT_CONT = 0xFF2E2E2E; ON_ACCENT_CONT = 0xFFF2F2F2;
        }
    }

    private void chooseScheme() {
        android.content.SharedPreferences prefs = getSharedPreferences("ui", MODE_PRIVATE);
        String cur = prefs.getString("scheme", "black");
        int sel = java.util.Arrays.asList(SCHEME_IDS).indexOf(cur);
        showStyled(new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Colours")
                .setSingleChoiceItems(SCHEME_NAMES, Math.max(sel, 0), (d, w) -> {
                    d.dismiss();
                    if (!SCHEME_IDS[w].equals(cur)) {
                        prefs.edit().putString("scheme", SCHEME_IDS[w]).apply();
                        recreate();
                    }
                })
                .setNegativeButton("Cancel", null).create());
    }

    /** Shows a dialog with Material 3 shape and colours (always dark, like the app). */
    private void showStyled(AlertDialog d) {
        d.getWindow().setBackgroundDrawable(
                new android.graphics.drawable.InsetDrawable(round(CARD_HI, 28), dp(16)));
        d.show();
        for (int b : new int[] {AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE})
            if (d.getButton(b) != null) {
                d.getButton(b).setTextColor(ACCENT);
                d.getButton(b).setAllCaps(false);
            }
    }

    private TextView text(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    private LinearLayout card(LinearLayout parent) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(18), dp(16), dp(18), dp(16));
        c.setBackground(round(CARD, 16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(12);
        parent.addView(c, lp);
        return c;
    }

    private void section(LinearLayout parent, String s) {
        TextView t = text(s, 14, ACCENT, true);
        t.setPadding(dp(16), dp(24), 0, dp(4));
        parent.addView(t);
    }

    private TextView infoRow(LinearLayout parent, String label) {
        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, dp(5), 0, dp(5));
        TextView l = text(label, 14, TEXT2, false);
        TextView v = text("…", 14, TEXT, true);
        v.setGravity(Gravity.END);
        row.addView(l, new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(v, new LinearLayout.LayoutParams(0, -2, 1.4f));
        parent.addView(row);
        return v;
    }

    private void setChip(TextView t, String label, String value, int color) {
        t.setText(value);
        t.setTextColor(color);
    }

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        applyScheme(getSharedPreferences("ui", MODE_PRIVATE).getString("scheme", "black"));
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(8), dp(16), dp(24));
        scroll.addView(root);
        scroll.setOnApplyWindowInsetsListener((v, ins) -> {
            android.graphics.Insets b = ins.getInsets(WindowInsets.Type.systemBars());
            v.setPadding(b.left, b.top, b.right, b.bottom);
            return WindowInsets.CONSUMED;
        });

        // Top app bar: title and subtitle, colour button on the right
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(4), dp(12), 0, dp(4));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView appTitle = text(getString(R.string.app_name), 22, TEXT, false);
        titles.addView(appTitle);
        titles.addView(text("Galaxy S21 (SM-G991B)", 14, TEXT2, false));
        bar.addView(titles, new LinearLayout.LayoutParams(0, -2, 1f));
        android.widget.ImageButton colours = new android.widget.ImageButton(this);
        colours.setImageResource(R.drawable.ic_palette);
        colours.setImageTintList(android.content.res.ColorStateList.valueOf(TEXT2));
        GradientDrawable oval = new GradientDrawable();
        oval.setShape(GradientDrawable.OVAL);
        oval.setColor(Color.WHITE);
        colours.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x1FFFFFFF), null, oval));
        colours.setContentDescription("Colours");
        colours.setOnClickListener(v -> chooseScheme());
        bar.addView(colours, new LinearLayout.LayoutParams(dp(48), dp(48)));
        root.addView(bar);

        LinearLayout status = card(root);
        chipLinux = infoRow(status, "Linux");
        chipKernel = infoRow(status, "Kernel");
        chipAccess = infoRow(status, "Access");

        banner = text("", 14, Color.WHITE, false);
        banner.setPadding(dp(16), dp(12), dp(16), dp(12));
        banner.setVisibility(View.GONE);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
        blp.topMargin = dp(12);
        root.addView(banner, blp);

        // Progress card (hidden until a copy runs)
        progressCard = card(root);
        progressText = text("", 14, TEXT, true);
        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(1000);
        progressBar.setProgressTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        progressBar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(CARD_HI));
        progressCard.addView(progressText);
        progressCard.addView(progressBar, new LinearLayout.LayoutParams(-1, dp(18)));
        progressCard.setVisibility(View.GONE);

        section(root, "Actions");
        aBoot = new Action(root, "Quickboot to Linux", "Restart the phone into Linux", true,
                this::confirmBoot);
        LinearLayout acts = card(root);
        acts.setPadding(0, 0, 0, 0);
        acts.setClipToOutline(true);
        aInstall = new Action(acts, "Install Linux",
                "Copy a Linux root image (rootfs.img) onto the phone", false,
                () -> pick(PICK_ROOTFS));
        aKernel = new Action(acts, "Flash Linux kernel",
                "Put the Linux kernel into the recovery slot (original is backed up first)", false,
                () -> pick(PICK_KERNEL));
        aResize = new Action(acts, "Resize Linux storage", "Give Linux more room on the phone",
                false, this::askResize);
        aBackup = new Action(acts, "Back up recovery",
                "Save the current recovery partition once", false,
                () -> confirm("Back up recovery?",
                        "Saves a copy of the current recovery partition to /data/o1s-linux/backup.",
                        () -> runCmd("backup", null, 180000)));
        aRestore = new Action(acts, "Restore original recovery",
                "Put the saved recovery back (Linux kernel is removed)", false,
                () -> confirm("Restore the original recovery?",
                        "Writes the saved recovery back over the Linux kernel. Quickboot stops working until you flash the kernel again.",
                        () -> runCmd("restore", null, 180000)));
        aRemove = new Action(acts, "Remove Linux", "Delete rootfs.img (the kernel stays)", false,
                () -> confirm("Delete Linux?",
                        "Deletes /data/o1s-linux/rootfs.img and everything stored inside Linux. This cannot be undone.",
                        () -> runCmd("remove-rootfs", null, 60000)));

        section(root, "Info");
        LinearLayout info = card(root);
        infoRom = infoRow(info, "ROM");
        infoEnc = infoRow(info, "Storage encryption");
        infoRecovery = infoRow(info, "Recovery slot");
        infoLinux = infoRow(info, "Linux image");
        infoFree = infoRow(info, "Free space");

        section(root, "Log");
        LinearLayout logCard = card(root);
        logView = text("", 12, TEXT2, false);
        logView.setTypeface(Typeface.MONOSPACE);
        logCard.addView(logView);

        setContentView(scroll);
        setAllEnabled(false);
        detect();
    }

    // ---------------------------------------------------------- detection

    private void detect() {
        String d = Backend.getprop("ro.product.vendor.device");
        if (d.isEmpty()) d = Backend.getprop("ro.product.device");
        deviceOk = "o1s".equals(d);
        setChip(chipLinux, "Linux", "checking…", TEXT2);
        setChip(chipKernel, "Kernel", "checking…", TEXT2);
        setChip(chipAccess, "Access", "checking…", TEXT2);
        if (!deviceOk) {
            setChip(chipAccess, "Access", "none", BAD);
            showBanner("This app is only for the Galaxy S21 (SM-G991B, o1s). This phone reports \""
                    + d + "\", so every action is disabled.", BAD);
            return;
        }
        final boolean romHelper = "1".equals(Backend.getprop("ro.o1s.linux_helper"));
        final boolean platformSigned = getPackageManager().checkSignatures("android",
                getPackageName()) == PackageManager.SIGNATURE_MATCH;
        if (romHelper && platformSigned) {
            backend = new Backend.Rom(this);
            refresh();
            return;
        }
        log(romHelper ? "This ROM has the helper service, but this app is not the ROM's copy. Trying root…"
                : "This ROM has no helper service. Trying root…");
        worker.execute(() -> {
            boolean present = Backend.Root.suPresent();
            boolean granted = present && Backend.Root.suGranted();
            ui.post(() -> {
                if (granted) {
                    try {
                        backend = new Backend.Root(installHelper());
                    } catch (IOException e) {
                        showBanner("Root works, but the helper could not be unpacked: " + e.getMessage(), BAD);
                        return;
                    }
                    refresh();
                } else {
                    setChip(chipAccess, "Access", "none", BAD);
                    setChip(chipLinux, "Linux", "unknown", TEXT2);
                    setChip(chipKernel, "Kernel", "unknown", TEXT2);
                    showBanner(present
                            ? "Root access was denied. Allow this app in your root manager, then reopen it."
                            : "This ROM has no Linux helper service and the phone isn't rooted, so nothing can be installed or booted from here. Use a ROM that includes the helper, or root the phone.",
                            BAD);
                }
            });
        });
    }

    /** Unpacks the helper script from the APK into the app's files dir. */
    private String installHelper() throws IOException {
        File f = new File(getFilesDir(), "o1s-linux-helper");
        try (InputStream in = getAssets().open("o1s-linux-helper");
             OutputStream out = new FileOutputStream(f)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
        if (!f.setReadable(true, false) || !f.setExecutable(true, false))
            throw new IOException("chmod failed");
        return f.getAbsolutePath();
    }

    // ------------------------------------------------------------- status

    private void refresh() {
        setChip(chipAccess, "Access", backend.label(), OK);
        runCmd("status", null, 60000);
    }

    private static Map<String, String> parse(String out) {
        Map<String, String> m = new HashMap<>();
        for (String line : out.split("\n")) {
            int eq = line.indexOf('=');
            if (eq > 0 && line.substring(0, eq).matches("[A-Z_]+")) m.put(line.substring(0, eq), line.substring(eq + 1));
        }
        return m;
    }

    private void applyState(Map<String, String> s) {
        state = s;
        boolean enc = !"off".equals(s.get("METADATA_ENCRYPTION"));
        String rec = s.getOrDefault("RECOVERY", "unknown");
        boolean rootfs = "yes".equals(s.get("ROOTFS"));
        boolean backup = "yes".equals(s.get("BACKUP"));

        setChip(chipLinux, "Linux", rootfs ? "installed" : "not installed", rootfs ? OK : WARN);
        setChip(chipKernel, "Kernel", "linux".equals(rec) ? "in recovery" : "not flashed",
                "linux".equals(rec) ? OK : WARN);

        infoRom.setText(s.getOrDefault("ROM", "?").replace('_', ' ') + " "
                + s.getOrDefault("ROM_VERSION", ""));
        infoEnc.setText(enc ? "whole disk (Linux can't use it)" : "per-file only");
        infoEnc.setTextColor(enc ? WARN : TEXT);
        infoRecovery.setText("linux".equals(rec) ? "Linux kernel"
                : "original".equals(rec) ? "original recovery"
                : backup ? "unknown image" : "recovery (no backup yet)");
        infoLinux.setText(rootfs ? gib(Long.parseLong(s.getOrDefault("ROOTFS_BYTES", "0"))) : "not installed");
        try {
            infoFree.setText(gib(Long.parseLong(s.getOrDefault("DATA_FREE_KB", "0")) * 1024));
        } catch (NumberFormatException e) {
            infoFree.setText("?");
        }

        if (enc) {
            showBanner("This ROM encrypts the whole storage, so Linux on the phone couldn't read it. Install a build made with metadata encryption turned off (needs one data wipe).", WARN);
        } else {
            banner.setVisibility(View.GONE);
        }

        String encReason = "Not possible on a whole-disk encrypted build";
        aBoot.set(!enc && rootfs && "linux".equals(rec),
                enc ? encReason : !rootfs ? "Install Linux first" : "Flash the Linux kernel first");
        aInstall.set(!enc, encReason);
        aKernel.set(true, null);
        aResize.set(!enc && rootfs, enc ? encReason : "Install Linux first");
        aBackup.set(!backup && !"linux".equals(rec), backup ? "Already backed up" : "Recovery holds Linux right now");
        aRestore.set(backup && !"original".equals(rec), !backup ? "No backup yet" : "Original recovery is already in place");
        aRemove.set(rootfs, "Linux is not installed");
    }

    private static String gib(long bytes) {
        if (Math.abs(bytes) < 1073741824L)
            return String.format(java.util.Locale.US, "%d MiB", bytes / 1048576L);
        return String.format(java.util.Locale.US, "%.1f GiB", bytes / 1073741824.0);
    }

    private void setAllEnabled(boolean on) {
        for (Action a : new Action[] {aBoot, aInstall, aKernel, aResize, aBackup, aRestore, aRemove})
            a.set(on, on ? null : "No access yet");
    }

    // ------------------------------------------------------------ running

    private void log(String s) {
        String cur = logView.getText().toString();
        String[] lines = (cur.isEmpty() ? s : cur + "\n" + s).split("\n");
        int from = Math.max(0, lines.length - 80);
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < lines.length; i++) sb.append(i > from ? "\n" : "").append(lines[i]);
        logView.setText(sb);
    }

    private void showBanner(String msg, int color) {
        banner.setText(msg);
        banner.setBackground(round((color & 0x00FFFFFF) | 0x33000000, 12));
        banner.setTextColor(TEXT);
        banner.setVisibility(View.VISIBLE);
    }

    /** Runs a helper command off the UI thread, then refreshes the status. */
    private void runCmd(String cmd, String arg, long timeoutMs) {
        runCmd(cmd, arg, timeoutMs, null);
    }

    /** Same, and runs onOk on the UI thread if the command succeeded. */
    private void runCmd(String cmd, String arg, long timeoutMs, Runnable onOk) {
        if (backend == null) return;
        busy = true;
        if (!"status".equals(cmd)) log("> " + cmd + (arg != null ? " " + arg : ""));
        worker.execute(() -> {
            String out;
            try {
                out = backend.run(cmd, arg, timeoutMs);
            } catch (IOException | RuntimeException e) {
                out = "RESULT=ERROR " + e.getMessage();
            }
            String st = null;
            if (!"status".equals(cmd)) {
                try {
                    st = backend.run("status", null, 60000);
                } catch (IOException | RuntimeException e) {
                    st = null;
                }
            }
            final String result = out, status = "status".equals(cmd) ? out : st;
            ui.post(() -> {
                busy = false;
                if (!"status".equals(cmd)) {
                    for (String line : result.split("\n"))
                        if (line.startsWith("INFO ") || line.startsWith("RESULT=")) log(line.replace("INFO ", "  "));
                }
                String last = lastResult(result);
                if (!last.equals("OK")) log("! " + cmd + ": " + last);
                if (status != null) applyState(parse(status));
                if (last.equals("OK") && onOk != null) onOk.run();
            });
        });
    }

    private static String lastResult(String out) {
        String r = "ERROR no result from helper";
        for (String line : out.split("\n"))
            if (line.startsWith("RESULT=")) r = line.substring(7);
        return r;
    }

    private void confirm(String title, String msg, Runnable yes) {
        showStyled(new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(title).setMessage(msg)
                .setPositiveButton("Continue", (d, w) -> yes.run())
                .setNegativeButton("Cancel", null).create());
    }

    // ----------------------------------------------------------- quickboot

    private void confirmBoot() {
        busy = true;
        worker.execute(() -> {
            String out;
            try {
                out = backend.run("check-boot", null, 60000);
            } catch (IOException | RuntimeException e) {
                out = "RESULT=ERROR " + e.getMessage();
            }
            final String r = lastResult(out);
            ui.post(() -> {
                busy = false;
                if (!r.equals("OK")) {
                    log("! quickboot: " + r);
                    return;
                }
                confirm("Restart into Linux?",
                        "Android closes and the phone restarts into Linux from the recovery slot.\n\nTo go back to Android, restart the phone normally (from Linux, or hold Power + Volume Down).",
                        () -> worker.execute(() -> {
                            try {
                                backend.rebootToLinux();
                            } catch (IOException e) {
                                ui.post(() -> log("! reboot: " + e.getMessage()));
                            }
                        }));
            });
        });
    }

    // -------------------------------------------------------------- resize

    private void askResize() {
        final long g = 1073741824L;
        long have = Long.parseLong(state.getOrDefault("ROOTFS_BYTES", "0"));
        // rootfs.img is sparse: count what it occupies now, since a full
        // Linux occupies its whole size. Older helpers only report the size.
        final long used = Long.parseLong(state.getOrDefault("ROOTFS_USED", String.valueOf(have)));
        long free = new StatFs("/data").getAvailableBytes();
        final int min = (int) Math.max(8, have / g + 1);
        // The helper keeps 1 GiB free; keep 2 GiB for Android to be safe.
        final int max = (int) Math.min(512, (used + free - 2 * g) / g);
        if (max < min) {
            log("! resize: not enough free space (" + gib(free) + " free)");
            return;
        }
        final SizePicker picker = new SizePicker(min, max, Math.min(max, Math.max(min, 64)), free,
                v -> "Android keeps about " + gib(free - Math.max(0, (long) v * g - used))
                        + " once Linux has filled it. Linux can only grow, never shrink. It enlarges its filesystem on the next boot.");
        showStyled(new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Resize Linux storage")
                .setView(picker.view)
                .setPositiveButton("Resize", (d, w) ->
                        runCmd("grow-rootfs", String.valueOf(picker.value()), 60000))
                .setNegativeButton("Cancel", null).create());
    }

    // --------------------------------------------------- pick, check, stage

    private void pick(int code) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        startActivityForResult(i, code);
    }

    @Override
    protected void onActivityResult(int code, int res, Intent data) {
        super.onActivityResult(code, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        String name = "file";
        long size = -1;
        try (Cursor c = getContentResolver().query(uri,
                new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                name = c.getString(0);
                if (!c.isNull(1)) size = c.getLong(1);
            }
        }
        if (size <= 0) {
            log("! " + name + ": size unknown, pick the file from local storage");
            return;
        }
        final String fname = name;
        final long fsize = size;
        busy = true;
        worker.execute(() -> {
            String problem = code == PICK_KERNEL ? checkKernel(uri, fsize) : checkRootfs(uri, fsize);
            ui.post(() -> {
                busy = false;
                if (problem != null) {
                    log("! " + fname + ": " + problem);
                    return;
                }
                if (code == PICK_KERNEL) {
                    confirm("Flash Linux kernel?",
                            fname + " (" + gib(fsize) + ")\n\nThis writes the RECOVERY partition only. The current recovery is backed up first if it hasn't been, and the write is verified by reading it back.",
                            () -> stage(uri, fsize, "kernel.img", "flash-kernel", 180000, null));
                } else {
                    askInstallSize(uri, fname, fsize);
                }
            });
        });
    }

    /** Checks the ANDROID! header, size and the o1s native-boot marker. */
    private String checkKernel(Uri uri, long size) {
        if (size > KERNEL_MAX) return "larger than the 64 MiB recovery partition";
        byte[] want = MARKER.getBytes();
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            byte[] head = new byte[8];
            if (in == null || in.read(head) != 8 || !new String(head, "US-ASCII").equals("ANDROID!"))
                return "not an Android boot image";
            byte[] buf = new byte[1 << 16];
            int match = 0, n;
            while ((n = in.read(buf)) > 0) {
                for (int i = 0; i < n; i++) {
                    match = buf[i] == want[match] ? match + 1 : (buf[i] == want[0] ? 1 : 0);
                    if (match == want.length) return null;
                }
            }
            return "not an o1s native Linux kernel (" + MARKER + " missing). Use recovery-o1s-native.img";
        } catch (IOException e) {
            return "cannot read: " + e.getMessage();
        }
    }

    /** Checks the ext4 superblock magic and free space on /data. */
    private String checkRootfs(Uri uri, long size) {
        if (size < 512L * 1024 * 1024) return "too small to be a Linux root image";
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            byte[] sb = new byte[1082];
            int got = 0, n;
            while (in != null && got < sb.length && (n = in.read(sb, got, sb.length - got)) > 0) got += n;
            if (got < sb.length || (sb[1080] & 0xff) != 0x53 || (sb[1081] & 0xff) != 0xef)
                return "not an ext4 image";
        } catch (IOException e) {
            return "cannot read: " + e.getMessage();
        }
        long free = new StatFs("/data").getAvailableBytes();
        if (free < size + 2L * 1073741824L)
            return "not enough free space (" + gib(free) + " free, need " + gib(size + 2L * 1073741824L) + ")";
        return null;
    }

    /** Streams the picked file into the helper's incoming dir, then runs cmd. */
    private void stage(Uri uri, long size, String target, String cmd, long timeoutMs,
            Runnable afterOk) {
        busy = true;
        progressCard.setVisibility(View.VISIBLE);
        progressText.setText("Copying " + target + "…");
        progressBar.setProgress(0);
        log("> copy " + target + " (" + gib(size) + ")");
        worker.execute(() -> {
            String err = null;
            try (InputStream in = getContentResolver().openInputStream(uri);
                 OutputStream out = backend.openIncoming(target)) {
                if (in == null) throw new IOException("cannot open the file");
                byte[] buf = new byte[1 << 20];
                long done = 0;
                int n, lastPermille = -1;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    done += n;
                    int pm = (int) (done * 1000 / size);
                    if (pm != lastPermille) {
                        lastPermille = pm;
                        final int p = pm;
                        final long d = done;
                        ui.post(() -> {
                            progressBar.setProgress(p);
                            progressText.setText("Copying " + target + "… " + gib(d) + " / " + gib(size));
                        });
                    }
                }
                if (done != size) throw new IOException("copied " + done + " of " + size + " bytes");
            } catch (IOException | RuntimeException e) {
                err = e.getMessage();
            }
            final String e = err;
            ui.post(() -> {
                progressCard.setVisibility(View.GONE);
                busy = false;
                if (e != null) {
                    log("! copy failed: " + e);
                    runCmd("clean-incoming", null, 60000);
                    return;
                }
                runCmd(cmd, null, timeoutMs, afterOk);
            });
        });
    }

    // ------------------------------------------------------- install size

    /**
     * Lets the user choose how big Linux's storage is. The image is copied
     * as-is, then grown (sparse) to the chosen size; Linux enlarges its
     * filesystem on first boot. Space is only really used as Linux fills it.
     */
    private void askInstallSize(Uri uri, String fname, long fsize) {
        final long g = 1073741824L;
        long free = new StatFs("/data").getAvailableBytes();
        final int min = (int) Math.max(8, (fsize + g - 1) / g);
        // Keep 2 GiB for Android; the image itself comes out of the free space.
        final int max = (int) Math.min(512, (free - 2 * g) / g);
        if (max < min) {
            log("! " + fname + ": not enough free space. Linux needs at least " + min
                    + " GiB and Android keeps 2 GiB, but only " + gib(free) + " is free.");
            return;
        }
        final SizePicker picker = new SizePicker(min, max, Math.min(max, Math.max(min, 32)), free,
                v -> "Android keeps about " + gib(free - (long) v * g)
                        + " once Linux has filled its storage. Space is only used as Linux needs it, and you can grow it later.");
        showStyled(new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("How much storage for Linux?")
                .setView(picker.view)
                .setPositiveButton("Next", (d, w) -> askPin(uri, fname, fsize, picker.value()))
                .setNegativeButton("Cancel", null).create());
    }

    /** Second setup step: the PIN for Linux's lock screen and sudo. */
    private void askPin(Uri uri, String fname, long fsize, int size) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24), dp(8), dp(24), 0);
        box.addView(text("Linux asks for this PIN on its lock screen and for admin tasks (sudo). 4 to 12 digits.",
                14, TEXT2, false));
        final android.widget.EditText p1 = pinField("PIN");
        final android.widget.EditText p2 = pinField("Repeat PIN");
        box.addView(p1);
        box.addView(p2);
        final TextView err = text("", 13, BAD, false);
        box.addView(err);
        final AlertDialog dlg = new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Choose a PIN for Linux")
                .setView(box)
                .setPositiveButton("Next", null)
                .setNegativeButton("Cancel", null).create();
        dlg.setOnShowListener(x -> dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String a = p1.getText().toString(), b = p2.getText().toString();
            if (!a.matches("[0-9]{4,12}")) {
                err.setText("Use 4 to 12 digits.");
                return;
            }
            if (!a.equals(b)) {
                err.setText("The two PINs are different.");
                return;
            }
            dlg.dismiss();
            final String pin = a;
            final long g = 1073741824L;
            confirm("Install Linux?",
                    fname + " (" + gib(fsize) + ")\nLinux storage: " + size + " GiB\nPIN: set"
                            + "\n\nThe image is copied to /data/o1s-linux/rootfs.img. An existing Linux install is replaced.",
                    () -> stage(uri, fsize, "rootfs.img", "install-rootfs", 120000,
                            () -> afterInstall((long) size * g > fsize ? size : 0, pin)));
        }));
        showStyled(dlg);
    }

    private android.widget.EditText pinField(String hint) {
        android.widget.EditText e = new android.widget.EditText(this);
        e.setHint(hint);
        e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER
                | android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        e.setFilters(new android.text.InputFilter[] {new android.text.InputFilter.LengthFilter(12)});
        e.setTextColor(TEXT);
        e.setHintTextColor(TEXT2);
        e.setBackgroundTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        return e;
    }

    /** After the image is installed: grow it (if asked) and hand over the PIN. */
    private void afterInstall(int growGiB, String pin) {
        Runnable account = () -> {
            busy = true;
            worker.execute(() -> {
                String err = null;
                try (OutputStream out = backend.openIncoming("account.conf")) {
                    out.write(("PIN=" + pin + "\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII));
                } catch (IOException | RuntimeException e) {
                    err = e.getMessage();
                }
                final String e = err;
                ui.post(() -> {
                    busy = false;
                    if (e != null) {
                        log("! saving the PIN failed: " + e + ". Linux will show a PIN on its first boot instead.");
                        runCmd("clean-incoming", null, 60000);
                    } else {
                        runCmd("set-account", null, 60000,
                                () -> log("  Linux is ready. Flash the Linux kernel if you haven't, then use Quickboot."));
                    }
                });
            });
        };
        if (growGiB > 0) runCmd("grow-rootfs", String.valueOf(growGiB), 60000, account);
        else account.run();
    }

    /**
     * Size chooser: preset steps that fit in the phone's free space
     * (16, 32, 64 ... GiB and Max) plus a slider for anything in between.
     */
    private final class SizePicker {
        private static final int[] STEPS = {16, 32, 64, 128, 256, 512};
        final LinearLayout view;
        private final int min;
        private final android.widget.SeekBar bar;
        private final java.util.List<TextView> chips = new java.util.ArrayList<>();
        private final java.util.List<Integer> chipValues = new java.util.ArrayList<>();

        SizePicker(int min, int max, int start, long free,
                java.util.function.IntFunction<String> noteFor) {
            this.min = min;
            bar = new android.widget.SeekBar(MainActivity.this);
            bar.setProgressTintList(android.content.res.ColorStateList.valueOf(ACCENT));
            bar.setThumbTintList(android.content.res.ColorStateList.valueOf(ACCENT));
            bar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(OUTLINE));
            bar.setMax(max - min);
            view = new LinearLayout(MainActivity.this);
            view.setOrientation(LinearLayout.VERTICAL);
            view.setPadding(dp(24), dp(8), dp(24), 0);

            final TextView value = text("", 28, TEXT, true);
            value.setGravity(Gravity.CENTER_HORIZONTAL);
            view.addView(value);

            TextView avail = text(gib(free) + " free on this phone", 13, TEXT2, false);
            avail.setGravity(Gravity.CENTER_HORIZONTAL);
            view.addView(avail);

            android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(MainActivity.this);
            hs.setHorizontalScrollBarEnabled(false);
            LinearLayout row = new LinearLayout(MainActivity.this);
            row.setPadding(0, dp(14), 0, dp(6));
            hs.addView(row);
            java.util.List<Integer> options = new java.util.ArrayList<>();
            for (int st : STEPS) if (st >= min && st <= max) options.add(st);
            if (options.isEmpty() || options.get(options.size() - 1) != max) options.add(max);
            for (final int opt : options) {
                TextView c = text(opt == max ? "Max · " + max + " GiB" : opt + " GiB", 14, TEXT, true);
                c.setPadding(dp(16), dp(6), dp(16), dp(6));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
                lp.rightMargin = dp(8);
                row.addView(c, lp);
                chips.add(c);
                chipValues.add(opt);
                c.setOnClickListener(v -> bar.setProgress(opt - min));
            }
            view.addView(hs);

            view.addView(bar, new LinearLayout.LayoutParams(-1, dp(48)));

            TextView range = text(min + " GiB", 12, TEXT2, false);
            TextView rangeMax = text(max + " GiB", 12, TEXT2, false);
            rangeMax.setGravity(Gravity.END);
            LinearLayout rr = new LinearLayout(MainActivity.this);
            rr.addView(range, new LinearLayout.LayoutParams(0, -2, 1f));
            rr.addView(rangeMax, new LinearLayout.LayoutParams(0, -2, 1f));
            view.addView(rr);

            final TextView note = text("", 13, TEXT2, false);
            note.setPadding(0, dp(12), 0, 0);
            view.addView(note);

            Runnable update = () -> {
                int v = value();
                value.setText(v + " GiB");
                note.setText(noteFor.apply(v));
                for (int i = 0; i < chips.size(); i++) {
                    boolean on = chipValues.get(i) == v;
                    GradientDrawable g = round(on ? ACCENT_CONT : 0, 8);
                    if (!on) g.setStroke(dp(1), OUTLINE);
                    chips.get(i).setBackground(g);
                    chips.get(i).setTextColor(on ? ON_ACCENT_CONT : TEXT);
                }
            };
            bar.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(android.widget.SeekBar b, int p, boolean user) {
                    update.run();
                }

                @Override
                public void onStartTrackingTouch(android.widget.SeekBar b) {
                }

                @Override
                public void onStopTrackingTouch(android.widget.SeekBar b) {
                }
            });
            // Start on the closest preset at or below the suggestion.
            int pick = options.get(0);
            for (int o : options) if (o <= start) pick = o;
            bar.setProgress(pick - min);
            update.run();
        }

        int value() {
            return min + bar.getProgress();
        }
    }

    @Override
    protected void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }
}
