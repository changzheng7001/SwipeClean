package com.stepx.swipeclean;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class DeckAndCalendarTest {
    private static int checked;

    public static void main(String[] args) {
        DeckMotion m = new DeckMotion(10);
        check(m.update(-90, 3) == DeckMotion.Direction.LEFT, "left starts incoming preview");
        check(m.update(-44, 48) == DeckMotion.Direction.LEFT, "axis hysteresis around diagonal");
        check(m.update(-15, -100) == DeckMotion.Direction.UP, "turn upwards");
        check(m.update(4, 115) == DeckMotion.Direction.DOWN, "turn downwards");
        check(m.update(100, 10) == DeckMotion.Direction.RIGHT, "right is undo");
        check(m.release(-9, 2, 45) == DeckMotion.Direction.NONE, "little movement canceled");
        check(m.release(-74, 77, 45) == DeckMotion.Direction.NONE, "diagonal release canceled");
        check(m.release(-100, 7, 45) == DeckMotion.Direction.LEFT, "left commits");
        check(m.release(7, -90, 45) == DeckMotion.Direction.UP, "up commits");
        check(m.release(5, 90, 45) == DeckMotion.Direction.DOWN, "down commits");
        check(DeckMotion.incomingPull(-85, 0, 300, 600, 10) > 0f, "left pulls the upcoming card");
        check(DeckMotion.incomingPull(0, -85, 300, 600, 10) > 0f, "up softly pulls the upcoming card");
        check(DeckMotion.incomingPull(0, 85, 300, 600, 10) > 0f, "down softly pulls the upcoming card");
        check(DeckMotion.incomingPull(85, 0, 300, 600, 10) == 0f, "right reveals no neighboring card");
        check(DeckMotion.incomingPull(4, 2, 300, 600, 10) == 0f, "micro-movement is stable");
        check(DeckMotion.incomingPull(30, 120, 300, 600, 10)
                < DeckMotion.incomingPull(0, 120, 300, 600, 10), "smoothly attenuate diagonal toward undo");
        check(DeckMotion.softSettle(0f) == 0f && DeckMotion.softSettle(1f) == 1f,
                "spring has stable endpoints");
        check(DeckMotion.softSettle(.86f) > 1f && DeckMotion.softSettle(.86f) < 1.05f,
                "small bounded overshoot");

        check(PhotoPresentation.shouldFill(false, 1080, 2400, 1080, 2400), "same-aspect portraits reach all edges without cropping");
        check(!PhotoPresentation.shouldFill(false, 1080, 2400, 1080, 2340), "near-aspect portrait edges are preserved");
        check(PhotoPresentation.frameRadius(true) == 30 && PhotoPresentation.frameRadius(false) == 0,
                "legacy inset radius, no corner cut in full mode");
        check(!PhotoPresentation.shouldFill(false, 1080, 2400, 1200, 1200), "square photo stays complete");
        check(!PhotoPresentation.shouldFill(false, 1080, 2400, 1600, 900), "landscape photo stays complete");
        check(!PhotoPresentation.shouldFill(true, 1080, 2400, 1080, 2400), "explicit complete mode always wins");
        check(!PhotoPresentation.shouldFill(false, 0, 2400, 1080, 2400), "defer aspect choice before layout");

        Set<Integer> dates = new HashSet<>(Arrays.asList(2, 8));
        SelectionStroke add = new SelectionStroke(dates, 3);
        check(add.visit(3), "add first date");
        check(!add.visit(3), "crossing date twice must not unselect");
        check(!add.visit(2), "adding stroke preserves existing selection");
        check(add.visit(4), "add adjacent date");
        check(dates.equals(new HashSet<>(Arrays.asList(2, 3, 4, 8))), "add stroke");
        SelectionStroke erase = new SelectionStroke(dates, 3);
        check(erase.visit(3) && erase.visit(2) && !erase.visit(9), "erase stroke stays in erase mode");
        erase.cancel();
        check(dates.equals(new HashSet<>(Arrays.asList(2, 3, 4, 8))), "interrupted stroke restores selection");

        long[] times = {100L, 200L, 100L, 300L};
        List<Integer> postponed = new ArrayList<>(Arrays.asList(0, 3, 1, 2));
        postponed.sort((a, b) -> PhotoOrder.newestFirst(times[a], String.valueOf(a), times[b], String.valueOf(b)));
        check(postponed.equals(Arrays.asList(3, 1, 0, 2)), "replay starts at the bottom, equal dates stable");
        check(DeckMotion.entryY(DeckMotion.Direction.UP, 100f) < 0f, "undo trash enters from above");
        check(DeckMotion.entryY(DeckMotion.Direction.DOWN, 100f) > 0f, "undo keep enters from below");
        check(DeckMotion.entryX(DeckMotion.Direction.LEFT, 100f) < 0f, "undo later enters from the left");
        check(DeckMotion.entryY(DeckMotion.Direction.LEFT, 100f) == 0f, "left undo stays on its axis");
        check(DeckMotion.entryX(DeckMotion.Direction.RIGHT, 100f) > 0f, "unseen cards still arrive from the right");
        for (int slot = 0; slot < BoardGeometry.SLOTS; slot++) {
            check(!BoardGeometry.isBlank(BoardGeometry.x(slot), BoardGeometry.y(slot)),
                    "tapping an occupied slot must not exit overview: " + slot);
        }
        check(BoardGeometry.isBlank(80, -110), "blank space exits overview");
        check(BoardGeometry.pixelToWorld(205, 105, 2) == 50f, "blank hit testing uses panned/zoomed coordinates");
        check(BoardGeometry.isInwardPinch(160, 128, 18), "actual inward pinch opens overview");
        check(!BoardGeometry.isInwardPinch(160, 150, 18), "small drift doesn't open overview");
        check(!BoardGeometry.isInwardPinch(160, 209, 18), "outward pinch doesn't open overview");
        check(BoardGeometry.clampZoom(.1f) == .62f && BoardGeometry.clampZoom(3f) == 1.8f,
                "zoom has bounded extent");
        check(DeckMotion.undoPull(40, 0, 300, 10) > 0f, "undo previews before commit");
        check(DeckMotion.undoPull(40, 100, 300, 10) == 0f, "vertical motion doesn't preview undo");
        check(DeckMotion.undoPull(200, 0, 300, 10) == 1f, "right pull can reach destination");
        check(DeckMotion.undoPull(55, 0, 300, 10) < .30f, "early drag doesn't race to center");
        check(DeckMotion.undoPull(-60, 0, 300, 10) == 0f, "left motion doesn't preview undo");

        ChromeLayout layout = new ChromeLayout(null);
        check(layout.row(ChromeLayout.TOP).equals(Arrays.asList("undo", "filter", "frame", "settings")), "default top");
        check(layout.row(ChromeLayout.HIDDEN).size() == 2, "optional tools begin hidden");
        layout.move("undo", ChromeLayout.BOTTOM, null);
        layout.move("review", ChromeLayout.BOTTOM, "undo");
        layout.move("board", ChromeLayout.BOTTOM, "review");
        check(layout.row(ChromeLayout.BOTTOM).equals(Arrays.asList("trash_stat", "keep_stat", "later_stat", "board", "review", "undo")), "drag and reorder bottom tools");
        check(new ChromeLayout(layout.save()).save().equals(layout.save()), "layout round trip");
        layout.move("settings", ChromeLayout.HIDDEN, null);
        check(layout.zone("settings") == ChromeLayout.TOP, "settings cannot become inaccessible");
        ChromeLayout bad = new ChromeLayout("undo,unknown:undo,review:settings,board");
        check(bad.row(ChromeLayout.TOP).equals(Arrays.asList("undo", "settings")), "normalizes unknown and duplicate tools");
        check(bad.row(ChromeLayout.BOTTOM).equals(Arrays.asList("review", "trash_stat", "keep_stat", "later_stat")),
                "old layouts get the movable stats without overwriting existing tools");
        layout.move(ChromeLayout.TRASH_STAT, ChromeLayout.TOP, ChromeLayout.SETTINGS);
        layout.move(ChromeLayout.LATER_STAT, ChromeLayout.HIDDEN, null);
        check(layout.zone(ChromeLayout.TRASH_STAT) == ChromeLayout.TOP
                && layout.zone(ChromeLayout.LATER_STAT) == ChromeLayout.HIDDEN, "stats can move independently");
        check(new ChromeLayout(layout.save()).zone(ChromeLayout.LATER_STAT) == ChromeLayout.HIDDEN,
                "hidden stats stay hidden after restart");

        java.util.Map<String, Integer> live = new java.util.HashMap<>();
        live.put("seen", 10); live.put("current", 20); live.put("next", 30); live.put("new", 40);
        DeckCheckpoint.Restored<Integer> r = DeckCheckpoint.restore(
                Arrays.asList("seen", "removed-earlier", "current", "removed-later", "next"), 2, live);
        check(r.cards.equals(Arrays.asList(10, 20, 30)), "restore excludes unavailable and unqueued cards");
        check(r.index == 1 && r.cards.get(r.index) == 20, "resume the same photo when a processed card is removed");
        check(DeckCheckpoint.restore(Arrays.asList("seen", "gone", "next"), 1, live).index == 1,
                "resume the next available photo if the current photo disappeared");
        check(DeckCheckpoint.restore(Arrays.asList("seen", "next"), 2, live).index == 2,
                "preserve an already finished deck");
        check(BoardGeometry.hit(-137, 0) == BoardGeometry.LATER, "left pile routes to later");
        check(BoardGeometry.hit(137, 54) == BoardGeometry.INCOMING, "right pile label routes to incoming");
        check(BoardGeometry.hit(0, -145) == BoardGeometry.TRASH, "top pile routes to trash");
        check(BoardGeometry.hit(0, 145) == BoardGeometry.KEEP, "bottom pile routes to keep");
        short[] keep = SwipePulse.make(DeckMotion.Direction.DOWN);
        short[] undo = SwipePulse.make(DeckMotion.Direction.RIGHT);
        check(keep.length == undo.length && keep.length < SwipePulse.RATE / 10, "brief effects under 100ms");
        check(keep[0] == 0 && Math.abs(keep[keep.length - 1]) < 5, "wave starts and ends without an abrupt jump");
        check(!Arrays.equals(keep, undo), "keep and undo have distinct sounds");
        check(BoardGeometry.pinchScale(200, 190) < 1.0, "visual scale moves before threshold");
        check(!BoardGeometry.isInwardPinch(200, 190, 18), "subthreshold pinch doesn't open board");
        check(BoardGeometry.pinchScale(200, 220) == 1.0, "outward zoom returns preview to rest");
        check(BoardGeometry.pinchScale(200, 0) == .72, "preview scale stays bounded");
        GuideProgress guide = new GuideProgress();
        check(!guide.observe(GuideProgress.KEEP) && guide.index() == 0, "a wrong real action cannot advance");
        check(guide.observe(GuideProgress.CLEAN) && guide.index() == 1, "real mark advances");
        check(!guide.observe(GuideProgress.OVERVIEW), "overview can't skip undo and sort practice");
        check(guide.observe(GuideProgress.UNDO) && guide.observe(GuideProgress.KEEP)
                && guide.observe(GuideProgress.LATER), "real deck actions advance in succession");
        check(guide.observe(GuideProgress.OVERVIEW) && !guide.complete(), "return from board still required");
        check(!guide.observe(GuideProgress.BACK), "help requires review before return");
        check(guide.observe(GuideProgress.REVIEW) && guide.observe(GuideProgress.BACK), "open actual review and return");
        check(guide.observe(GuideProgress.FILTER) && guide.observe(GuideProgress.FRAME), "filter and framing learned");
        check(guide.observe(GuideProgress.LAYOUT) && !guide.complete(), "a real drop opens last page");
        check(guide.skip() && guide.complete() && !guide.skip(), "finish the notes; completion is idempotent");
        GuideProgress cannotPerform = new GuideProgress();
        check(cannotPerform.skip() && cannotPerform.step().equals(GuideProgress.UNDO), "a user may skip an unavailable gesture");

        java.util.List<ToolDrop.Row> tools = java.util.Arrays.asList(
                new ToolDrop.Row(5, 55, 300, java.util.Arrays.asList("undo", "frame", "settings"),
                        new float[]{0, 100, 200}, new float[]{50, 150, 250}),
                new ToolDrop.Row(60, 110, 300, java.util.Arrays.asList("trash_stat", "later_stat"),
                        new float[]{0, 150}, new float[]{75, 225}));
        check("frame".equals(ToolDrop.at(tools, "undo", 25, 30).before), "the dragged button is not an insertion anchor");
        ToolDrop.Slot between = ToolDrop.at(tools, "undo", 285, 54);
        check("trash_stat".equals(between.before) && between.x == 300 && between.top == 5, "top row's end inserts at the boundary");
        check("later_stat".equals(ToolDrop.at(tools, "trash_stat", 95, 61).before), "second row respects visual position");
        check(ToolDrop.at(tools, "frame", 285, 114).before == null, "right of last row appends at bottom");
        check(ToolDrop.at(java.util.Collections.singletonList(new ToolDrop.Row(0, 54, 11,
                java.util.Collections.emptyList(), new float[0], new float[0])), "undo", 2, 27).before == null,
                "an empty visible shelf has a valid insert point");
        ChromeLayout reverted = new ChromeLayout(null);
        String original = reverted.save();
        reverted.move(ChromeLayout.SETTINGS, ChromeLayout.HIDDEN, null);
        check(original.equals(reverted.save()), "Settings cannot be hidden from edit tray");
        reverted.move(ChromeLayout.LATER_STAT, ChromeLayout.TOP, ChromeLayout.FILTER);
        check(reverted.row(ChromeLayout.TOP).indexOf(ChromeLayout.LATER_STAT)
                == reverted.row(ChromeLayout.TOP).indexOf(ChromeLayout.FILTER) - 1,
                "dropping into another shelf preserves the insertion order");
        check(!guide.observe(GuideProgress.BACK), "completion idempotent");
        check(ChromeLayout.label(ChromeLayout.TRASH_STAT).equals("清理")
                && ChromeLayout.label(ChromeLayout.KEEP_STAT).equals("保留"), "consistent visible stat names");
        System.out.println("Deck/Calendar: " + checked + " checks passed.");
    }

    private static void check(boolean success, String label) {
        if (!success) throw new AssertionError(label);
        checked++;
    }
}
