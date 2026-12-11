package com.stepx.swipeclean;

import android.app.Activity;
import android.content.ClipData;
import android.graphics.Color;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.function.Consumer;

/** Drag controls between the top, bottom and hidden shelves. The draft commits only on Save. */
final class ChromeEditor {
    private final Activity owner;
    private final LinearLayout content;
    private ChromeLayout draft;
    private final String[] names = {"顶部工具栏", "底部工具栏", "未显示"};

    private ChromeEditor(Activity owner, ChromeLayout layout) {
        this.owner = owner;
        draft = new ChromeLayout(layout.save());
        content = new LinearLayout(owner);
        content.setOrientation(LinearLayout.VERTICAL);
        render();
    }

    static void show(Activity owner, ChromeLayout layout, Consumer<ChromeLayout> onSave) {
        ChromeEditor editor = new ChromeEditor(owner, layout);
        ScrollView scroll = new ScrollView(owner);
        scroll.addView(editor.content);
        GlassSheet sheet = new GlassSheet(owner, "自定义工具栏", scroll);
        sheet.action("恢复默认", false, () -> {
            editor.draft = new ChromeLayout(null);
            editor.render();
        });
        sheet.action("保存布局", true, () -> {
            onSave.accept(editor.draft);
            sheet.dismiss();
        });
        sheet.show();
    }

    private void render() {
        content.removeAllViews();
        TextView help = text("长按拖动，可换行或改变顺序。点一下也可换区。待清理、已保留、稍后也能移动；设置键不能隐藏。");
        help.setPadding(dp(2), 0, dp(2), dp(8));
        content.addView(help);
        for (int z = 0; z < names.length; z++) {
            final int zone = z;
            TextView heading = text(names[z]);
            heading.setPadding(dp(3), dp(8), 0, dp(4));
            content.addView(heading);
            HorizontalScrollView gallery = new HorizontalScrollView(owner);
            gallery.setFillViewport(true);
            gallery.setHorizontalScrollBarEnabled(false);
            LinearLayout row = new LinearLayout(owner);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(4), dp(2), dp(4), dp(2));
            row.setMinimumHeight(dp(54));
            row.setBackground(Glass.panel(density(), 16, false));
            gallery.addView(row, new HorizontalScrollView.LayoutParams(-2, -2));
            content.addView(gallery, new LinearLayout.LayoutParams(-1, -2));
            for (String key : draft.row(zone)) {
                TextView tool = GlassSheet.button(owner, ChromeLayout.label(key), false, () -> {
                    int dest = (draft.zone(key) + 1) % names.length;
                    if (ChromeLayout.SETTINGS.equals(key) && dest == ChromeLayout.HIDDEN) dest = ChromeLayout.TOP;
                    draft.move(key, dest, null);
                    render();
                });
                tool.setTag(key);
                tool.setContentDescription(ChromeLayout.label(key) + "，" + names[zone] + "，点按换区，长按拖动");
                tool.setOnLongClickListener(v -> v.startDragAndDrop(ClipData.newPlainText("toolbar", key),
                        new View.DragShadowBuilder(v), key, 0));
                row.addView(tool, new LinearLayout.LayoutParams(-2, -2));
            }
            row.setOnDragListener((v, e) -> {
                if (!(e.getLocalState() instanceof String)) return false;
                String key = (String) e.getLocalState();
                switch (e.getAction()) {
                    case DragEvent.ACTION_DRAG_STARTED:
                        return !(zone == ChromeLayout.HIDDEN && ChromeLayout.SETTINGS.equals(key));
                    case DragEvent.ACTION_DRAG_ENTERED:
                        row.setBackground(Glass.panel(density(), 16, true));
                        return true;
                    case DragEvent.ACTION_DRAG_EXITED:
                    case DragEvent.ACTION_DRAG_ENDED:
                        row.setBackground(Glass.panel(density(), 16, false));
                        return true;
                    case DragEvent.ACTION_DROP:
                        String before = null;
                        for (int i = 0; i < row.getChildCount(); i++) {
                            View other = row.getChildAt(i);
                            if (key.equals(other.getTag())) {
                                if (e.getX() >= other.getLeft() && e.getX() <= other.getRight()) return true;
                                continue;
                            }
                            if (e.getX() < (other.getLeft() + other.getRight()) / 2f) {
                                before = (String) other.getTag();
                                break;
                            }
                        }
                        draft.move(key, zone, before);
                        content.post(this::render);
                        return true;
                    default:
                        return true;
                }
            });
        }
    }

    private TextView text(String value) {
        TextView v = new TextView(owner);
        v.setText(value);
        v.setTextColor(Color.WHITE);
        v.setTextSize(13);
        return v;
    }

    private float density() { return owner.getResources().getDisplayMetrics().density; }
    private int dp(int n) { return Math.round(n * density()); }
}
