import android.graphics.Rect;
import com.dsh.agzh.A11ySettingsHelper;
import com.dsh.agzh.Dict;
import com.dsh.agzh.PageAnalyzer;
import com.dsh.agzh.PrefetchCache;
import com.dsh.agzh.Snap;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;

/** Lightweight zero-dependency JVM unit test runner for antigravity-zh-shell v0.2.0. */
public class AgZhUnitTests {
    private static int passed = 0;
    private static int failed = 0;

    private static void checkEq(String name, Object expected, Object actual) {
        if ((expected == null && actual == null) || (expected != null && expected.equals(actual))) {
            passed++;
        } else {
            failed++;
            System.err.println("FAIL [" + name + "]: expected=<" + expected + "> actual=<" + actual + ">");
        }
    }

    private static void checkTrue(String name, boolean cond) {
        if (cond) {
            passed++;
        } else {
            failed++;
            System.err.println("FAIL [" + name + "]: expected true");
        }
    }

    public static void main(String[] args) throws Exception {
        String dictPath = args.length > 0 ? args[0] : "assets/dict.json";
        String json = new String(Files.readAllBytes(Paths.get(dictPath)), StandardCharsets.UTF_8);
        Dict dict = Dict.fromJson(json);

        // --- 1. Dict core & anti-hijacking tests ---
        checkTrue("dict exact count > 1300", dict.exactCount() > 1300);
        checkTrue("dict rule count > 200", dict.ruleCount() > 200);
        checkEq("exact Run terminal command?", "运行终端命令？", dict.translate("Run terminal command?"));
        checkEq("exact Connect error", "连接错误", dict.translate("Connect error"));
        checkEq("exact mistranslation fixed Turn activity", "轮次活动", dict.translate("Turn activity"));
        checkEq("exact mistranslation fixed Checked", "已选中", dict.translate("Checked"));
        checkEq("exact mistranslation fixed Not checked", "未选中", dict.translate("Not checked"));
        checkEq("exact Unpin aligned", "取消置顶", dict.translate("Unpin"));
        checkEq("trimmed key e.g. Api-Token", "例如 Api-Token", dict.translate("e.g. Api-Token "));

        // Specificity ordering: longer/more specific templates must beat broader ones
        String modelRes = dict.translate("Model: Gemini 2.5 Pro, High");
        checkTrue("Model 2-arg beats 1-arg", modelRes != null && modelRes.contains("Gemini 2.5 Pro") && modelRes.contains("High") && !modelRes.contains(", High,"));
        String showRes = dict.translate("Showing first 10 of 50.");
        checkTrue("Showing first X of Y beats X", showRes != null && showRes.contains("10") && showRes.contains("50") && !showRes.contains("of"));
        String skillRes = dict.translate("Install this skill from GitHub on MyPC?");
        checkTrue("Install skill beats Install %1$s?", skillRes != null && skillRes.contains("GitHub") && skillRes.contains("MyPC") && !skillRes.contains("this skill from"));
        String remRes = dict.translate("Remove DemoPlugin?");
        checkTrue("Remove %1$s? beats Remove %1$s", remRes != null && remRes.contains("？") && !remRes.endsWith("?"));

        // ICU nested placeholder plural support
        String diff3 = dict.translate("Showing the first 10 of 3 diff lines.");
        checkEq("ICU nested plural n=3", "显示 3 行差异中的前 10 行。", diff3);
        String diff1 = dict.translate("Showing the first 1 of 1 diff line.");
        checkEq("ICU nested plural n=1", "显示 1 行差异中的前 1 行。", diff1);

        // Android <plurals> coverage
        checkEq("plural attach 1", "每条消息最多可附加 1 个文件。", dict.translate("You can attach up to 1 file per message."));
        checkEq("plural attach 5", "每条消息最多可附加 5 个文件。", dict.translate("You can attach up to 5 files per message."));
        checkEq("plural bg tasks 2", "2 个后台任务", dict.translate("2 background tasks"));
        checkEq("plural step summary failed", "2/5 步 · 1 失败", dict.translate("2/5 steps · 1 failed"));
        checkEq("plural subagents running", "3 个子智能体运行中", dict.translate("3 subagents running"));
        checkEq("plural thought steps", "思考（4 步）", dict.translate("Thought (4 steps)"));
        checkEq("plural used more", "使用了 grep 等另外 2 项", dict.translate("Used grep and 2 more"));
        checkEq("plural see more", "查看另外 6 项", dict.translate("See 6 more"));
        checkEq("plural repos", "3 个仓库", dict.translate("3 repos"));

        // QuickJS UI / approval / Mesh strings
        checkEq("qbc File Access Request", "文件访问请求", dict.translate("File Access Request"));
        checkEq("qbc Command Approval Required", "需要批准命令", dict.translate("Command Approval Required"));
        checkEq("qbc Allow file", "允许智能体访问此文件？", dict.translate("Allow the agent to access this file?"));
        checkEq("qbc Computer offline", "此电脑已离线。", dict.translate("Computer is offline."));
        checkEq("qbc Working dir template", "工作目录：/home/user/proj", dict.translate("Working directory: /home/user/proj"));
        checkEq("qbc curl quote norm", "此对话已不可用", dict.translate("This conversation is no longer available"));

        // Very long input must not stall or crash
        StringBuilder huge = new StringBuilder();
        for (int i = 0; i < 800; i++) huge.append('a');
        checkEq("oversized input returns null safely", null, dict.translate(huge.toString()));
        checkEq("null input returns null", null, dict.translate(null));

        // --- 2. A11ySettingsHelper tests ---
        String pkg = "com.dsh.agzh";
        String cls = "com.dsh.agzh.ZhService";
        checkTrue("a11y empty does not contain", !A11ySettingsHelper.containsService("", pkg, cls));
        checkTrue("a11y null string does not contain", !A11ySettingsHelper.containsService("null", pkg, cls));
        checkTrue("a11y prefix collision rejected", !A11ySettingsHelper.containsService("com.dsh.agzh.other/com.dsh.agzh.ZhService", pkg, cls));
        checkTrue("a11y short name detected", A11ySettingsHelper.containsService("com.other/.Svc:com.dsh.agzh/.ZhService", pkg, cls));
        checkEq("a11y add to null", "com.dsh.agzh/com.dsh.agzh.ZhService", A11ySettingsHelper.addService("null", pkg, cls));
        checkEq("a11y add preserves others", "com.foo/.Bar:com.dsh.agzh/com.dsh.agzh.ZhService", A11ySettingsHelper.addService("com.foo/.Bar", pkg, cls));
        checkEq("a11y add idempotent short", "com.foo/.Bar:com.dsh.agzh/.ZhService", A11ySettingsHelper.addService("com.foo/.Bar:com.dsh.agzh/.ZhService", pkg, cls));
        checkEq("a11y remove preserves others cleanly", "com.foo/.Bar:com.baz/.Qux", A11ySettingsHelper.removeService("com.foo/.Bar:com.dsh.agzh/.ZhService:com.baz/.Qux", pkg, cls));
        checkEq("a11y remove substring neighbor intact", "com.dsh.agzh.extra/com.dsh.agzh.ZhService", A11ySettingsHelper.removeService("com.dsh.agzh/com.dsh.agzh.ZhService:com.dsh.agzh.extra/com.dsh.agzh.ZhService", pkg, cls));

        // --- 3. PrefetchCache tests ---
        List<PrefetchCache.Block> orig = Arrays.asList(
                new PrefetchCache.Block(0, "line1\nline2\tindented\\path", 100),
                new PrefetchCache.Block(2, "继续", 200),
                new PrefetchCache.Block(0, "OK", 300),
                new PrefetchCache.Block(2, "继续", 400)
        );
        String ser = PrefetchCache.serialize("c:Test\nChat", orig);
        List<PrefetchCache.Block> des = PrefetchCache.deserialize(ser, "c:Test\nChat");
        checkTrue("cache multiline deserialize non-null", des != null);
        checkEq("cache preserves duplicates count=4", 4, des.size());
        checkEq("cache preserves multiline+tab+backslash", "line1\nline2\tindented\\path", des.get(0).raw);

        File tmp = File.createTempFile("agzh_cache_", ".txt");
        try {
            checkTrue("cache saveToFile ok", PrefetchCache.saveToFile(tmp, "c:Demo", orig));
            List<PrefetchCache.Block> loaded = PrefetchCache.loadFromFile(tmp, "c:Demo");
            checkEq("cache file roundtrip size", 4, loaded == null ? -1 : loaded.size());
        } finally {
            tmp.delete();
        }

        // Legacy v1 cache compatibility
        String legacy = "KEY\tc:Old\n0\t50\tHello world\n";
        List<PrefetchCache.Block> legacyLoaded = PrefetchCache.deserialize(legacy, "c:Old");
        checkEq("cache v1 compat", "Hello world", legacyLoaded == null ? null : legacyLoaded.get(0).raw);

        // Overlap-aware merge preserves legitimate repeated messages while deduping scroll overlap
        List<PrefetchCache.Block> w1 = Arrays.asList(
                new PrefetchCache.Block(2, "继续", 100),
                new PrefetchCache.Block(0, "Step 1 done", 150),
                new PrefetchCache.Block(0, "Step 2 done", 200)
        );
        List<PrefetchCache.Block> w2 = Arrays.asList(
                new PrefetchCache.Block(0, "Step 1 done", 100),
                new PrefetchCache.Block(0, "Step 2 done", 150),
                new PrefetchCache.Block(2, "继续", 200),
                new PrefetchCache.Block(0, "Step 3 done", 250)
        );
        List<PrefetchCache.Block> merged = PrefetchCache.mergePageWindow(w1, w2);
        checkEq("mergePageWindow size=5 (keeps second 继续)", 5, merged.size());
        checkEq("mergePageWindow tail", "Step 3 done", merged.get(4).raw);
        List<PrefetchCache.Block> mergedSame = PrefetchCache.mergePageWindow(merged, w2);
        checkEq("mergePageWindow idempotent on same tail", 5, mergedSame.size());

        // --- 4. PageAnalyzer tests ---
        Snap popup = new Snap();
        popup.hasTarget = true;
        Snap.N pr = new Snap.N();
        pr.bounds = new Rect(300, 100, 600, 500);
        popup.nodes.add(pr);
        Snap.N item = new Snap.N();
        item.parent = 0; item.clickable = true; item.bounds = new Rect(310, 120, 590, 180);
        popup.nodes.add(item);
        Snap.N t1 = new Snap.N();
        t1.parent = 1; t1.text = "Delete"; t1.bounds = new Rect(330, 130, 450, 170);
        Snap.N t2 = new Snap.N();
        t2.parent = 1; t2.text = "Permanent"; t2.bounds = new Rect(460, 130, 580, 170);
        popup.nodes.add(t1); popup.nodes.add(t2);
        checkEq("detect popup", PageAnalyzer.PAGE_POPUP, PageAnalyzer.detect(popup));
        List<PageAnalyzer.BlockRow> prows = PageAnalyzer.extractPopupRows(popup);
        checkEq("popup row count", 1, prows.size());
        checkEq("popup clickAnchor uses single child", "Delete", prows.get(0).clickAnchor);

        Snap newRun = new Snap();
        newRun.hasTarget = true;
        Snap.N nr = new Snap.N();
        nr.bounds = new Rect(0, 0, 636, 1400);
        newRun.nodes.add(nr);
        Snap.N prompt = new Snap.N();
        prompt.parent = 0; prompt.text = "What should we work on?"; prompt.bounds = new Rect(100, 500, 500, 560);
        newRun.nodes.add(prompt);
        Snap.N projPill = new Snap.N();
        projPill.parent = 0; projPill.clickable = true; projPill.bounds = new Rect(30, 1050, 260, 1110);
        newRun.nodes.add(projPill);
        Snap.N projTxt = new Snap.N();
        projTxt.parent = 2; projTxt.text = "my-repo"; projTxt.bounds = new Rect(50, 1060, 240, 1100);
        newRun.nodes.add(projTxt);
        Snap.N ed = new Snap.N();
        ed.parent = 0; ed.editable = true; ed.bounds = new Rect(30, 1130, 600, 1260);
        newRun.nodes.add(ed);
        checkEq("detect new run", PageAnalyzer.PAGE_NEW_RUN, PageAnalyzer.detect(newRun));
        checkEq("dynamic project label", "my-repo", PageAnalyzer.findCurrentProjectLabel(newRun));

        // Conversation translation safety guard
        checkTrue("user msg never translated", !PageAnalyzer.shouldTranslateConversationText(2, "Settings"));
        checkTrue("plain English prose not translated", !PageAnalyzer.shouldTranslateConversationText(0, "Copy"));
        checkTrue("plain code block not translated", !PageAnalyzer.shouldTranslateConversationText(0, "void main() {\n  return;\n}"));
        checkTrue("UI status translated", PageAnalyzer.shouldTranslateConversationText(0, "Worked for 12s"));
        checkTrue("UI approval translated", PageAnalyzer.shouldTranslateConversationText(0, "Run terminal command?"));
        checkTrue("UI plural status translated", PageAnalyzer.shouldTranslateConversationText(0, "2/5 steps · 1 failed"));
        checkTrue("clickable control translated", PageAnalyzer.shouldTranslateConversationText(1, "Allow this time"));
        checkTrue("clickable path skipped", !PageAnalyzer.shouldTranslateConversationText(1, "/data/local/tmp/test.sh"));

        System.out.println("UNIT TESTS SUMMARY: passed=" + passed + " failed=" + failed);
        if (failed > 0) System.exit(1);
    }
}
