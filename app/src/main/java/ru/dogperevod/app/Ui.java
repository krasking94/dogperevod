package ru.dogperevod.app;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

abstract class Ui extends Activity {
    static final int INK = 0xff192535, MUTED = 0xff556270, BG = 0xfff6f7f4,
            BLUE = 0xff344fce, SUN = 0xffffd477, WHITE = 0xffffffff, LILAC = 0xffe6ebff,
            RED = 0xffae3c29, GREEN = 0xff146555, MINT = 0xffdaf3e9;
    static final int[] ACCENTS = {BLUE, GREEN, RED};
    static final int[] PALE = {LILAC, MINT, 0xffffe5d7};
    static final int[] ICONS = {R.drawable.ic_voice, R.drawable.ic_walk, R.drawable.ic_home};
    private static final int[] TABS = {R.drawable.ic_paw, R.drawable.ic_sound, R.drawable.ic_journal};
    private static final String[] TITLES = {"Команды", "Разбор", "Журнал"};
    LinearLayout page;
    ScrollView scroll;
    int tab;

    abstract void navigate(int destination);
    abstract void help();

    int dp(float n) { return Math.round(n * getResources().getDisplayMetrics().density); }

    LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    LinearLayout row() {
        LinearLayout layout = new LinearLayout(this);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    void pad(View v, int x, int y) { v.setPadding(dp(x), dp(y), dp(x), dp(y)); }

    <T extends View> T add(LinearLayout parent, T view, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                parent.getOrientation() == LinearLayout.VERTICAL ? MATCH_PARENT : WRAP_CONTENT, WRAP_CONTENT);
        params.topMargin = dp(top);
        parent.addView(view, params);
        return view;
    }

    <T extends View> T flex(LinearLayout parent, T view) {
        parent.addView(view, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        return view;
    }

    TextView label(String s, int size, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(s);
        v.setTextColor(color);
        v.setTextSize(size);
        v.setIncludeFontPadding(false);
        v.setLineSpacing(0, 1.07f);
        if (bold) {
            v.setTypeface(Typeface.DEFAULT_BOLD);
            v.setLetterSpacing(-.018f);
        }
        return v;
    }

    TextView note(LinearLayout parent, String s, int top) {
        return add(parent, label(s, 15, MUTED, false), top);
    }

    TextView title(String s) { return add(page, label(s, 29, INK, true), 10); }

    LinearLayout card(int margin) {
        LinearLayout box = add(page, column(), margin);
        box.setBackground(round(WHITE, 22));
        pad(box, 18, 17);
        return box;
    }

    GradientDrawable round(int fill, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radius));
        return d;
    }

    void action(View v, int bg, int radius, Runnable click) {
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x23142952), round(bg, radius),
                round(WHITE, radius)));
        v.setSoundEffectsEnabled(false);
        v.setFocusable(true);
        v.setOnClickListener(x -> click.run());
        v.setMinimumHeight(dp(48));
    }

    TextView button(String title, int bg, int text, Runnable click) {
        Button v = new Button(this, null, 0);
        v.setText(title);
        v.setAllCaps(false);
        v.setTextColor(text);
        v.setTextSize(16);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setGravity(Gravity.CENTER);
        action(v, bg, 18, click);
        pad(v, 12, 14);
        return v;
    }

    ImageView icon(int src, int fg, int bg, int size, int side) {
        ImageView image = new ImageView(this);
        image.setImageResource(src);
        image.setColorFilter(fg);
        image.setBackground(round(bg, side / 2));
        pad(image, (side - size) / 2, (side - size) / 2);
        image.setLayoutParams(new LinearLayout.LayoutParams(dp(side), dp(side)));
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return image;
    }

    void shell() {
        LinearLayout base = column();
        base.setBackgroundColor(BG);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            base.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
        }
        scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        base.addView(scroll, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        page = column();
        int margin = Math.max(18, (getResources().getConfiguration().screenWidthDp - 550) / 2);
        page.setPadding(dp(margin), dp(8), dp(margin), dp(24));
        scroll.addView(page, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        LinearLayout header = add(page, row(), 0);
        header.addView(icon(R.drawable.ic_paw, WHITE, BLUE, 23, 37));
        TextView name = flex(header, label("ДогПеревод", 21, INK, true));
        pad(name, 10, 0);
        ImageView info = icon(R.drawable.ic_help, INK, BG, 26, 48);
        action(info, BG, 24, this::help);
        info.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        info.setContentDescription("Как пользоваться");
        header.addView(info);
        LinearLayout menu = add(base, row(), 0);
        menu.setBackgroundColor(WHITE);
        pad(menu, margin - 12, 7);
        for (int i = 0; i < TITLES.length; i++) {
            int dest = i;
            int tint = tab == i ? BLUE : MUTED;
            LinearLayout item = flex(menu, column());
            item.setGravity(Gravity.CENTER);
            item.addView(icon(TABS[i], tint, 0, 24, 30));
            add(item, label(TITLES[i], 13, tint, true), 1).setGravity(Gravity.CENTER);
            action(item, tab == i ? LILAC : WHITE, 19, () -> navigate(dest));
            item.setSelected(tab == i);
            pad(item, 0, 5);
        }
        setContentView(base);
    }

    void hero(String heading, String description, int bg) {
        FrameLayout banner = add(page, new FrameLayout(this), 12);
        banner.setBackground(round(bg, 25));
        banner.setClipToOutline(true);
        banner.setMinimumHeight(dp(154));
        int width = Math.min(550, getResources().getConfiguration().screenWidthDp - 36);
        int artWidth = (int) Math.min(200, width * .48f);
        ImageView dog = new ImageView(this);
        dog.setImageResource(R.drawable.shepherd);
        dog.setScaleType(ImageView.ScaleType.FIT_END);
        dog.setTranslationX(dp(9));
        banner.addView(dog, new FrameLayout.LayoutParams(dp(artWidth), dp(148),
                Gravity.END | Gravity.BOTTOM));
        LinearLayout copy = column();
        copy.setPadding(dp(19), dp(18), dp(artWidth - 4), dp(18));
        add(copy, label(heading, width < 330 ? 23 : 27, INK, true), 0);
        add(copy, label(description, 15, INK, false), 8);
        banner.addView(copy, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER_VERTICAL));
    }

    final class Wave extends View {
        private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float[] levels;
        Wave(short[] pcm, int color, int bars) {
            super(Ui.this);
            levels = Signals.waveform(pcm, bars);
            pen.setStrokeCap(Paint.Cap.ROUND);
            pen.setColor(color);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        @Override protected void onDraw(Canvas canvas) {
            float step = (float) getWidth() / levels.length;
            pen.setStrokeWidth(Math.min(step * .58f, dp(3)));
            for (int i = 0; i < levels.length; i++) {
                float x = step * (i + .5f);
                float h = getHeight() / 2f;
                float delta = Math.max(1f, (h - dp(2)) * levels[i]);
                canvas.drawLine(x, h - delta, x, h + delta, pen);
            }
        }
    }
}
