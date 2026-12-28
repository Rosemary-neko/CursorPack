import io.github.yg.cursorpack.parser.*;
import io.github.yg.cursorpack.model.*;
import java.io.File;
import java.io.FileInputStream;
import java.util.Map;

public class ParserTest {
    static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new RuntimeException("ASSERT FAILED: " + msg);
        System.out.println("[PASS] " + msg);
    }

    public static void main(String[] args) throws Exception {
        File dir = new File(args[0]);
        // 1. Parse Arrow.cur hotspot (4,2) & size 32
        byte[] cur = java.nio.file.Files.readAllBytes(new File(dir, "extracted/Arrow.cur").toPath());
        CursorImage arrow = AniCurParser.parse(cur);
        assertTrue(arrow.width == 32 && arrow.height == 32, "cur size 32x32 got " + arrow.width + "x" + arrow.height);
        assertTrue(arrow.hotSpotX == 4f && arrow.hotSpotY == 2f, "cur hotspot (4,2) got " + arrow.hotSpotX + "," + arrow.hotSpotY);
        assertTrue(!arrow.isAnimated(), "cur not animated");

        // 2. Parse .ani spinner: 12 frames, 65ms -> jiffies=4 -> round(4*1000/60)=67ms, hotspot 16,16
        byte[] ani = java.nio.file.Files.readAllBytes(new File(dir, "extracted/Working.ani").toPath());
        CursorImage spin = AniCurParser.parse(ani);
        assertTrue(spin.isAnimated() && spin.frameCount() == 12, "ani 12 frames got " + spin.frameCount());
        assertTrue(spin.durationMs >= 60 && spin.durationMs <= 70, "ani duration ~67ms got " + spin.durationMs);
        assertTrue(spin.hotSpotX == 16f && spin.hotSpotY == 16f, "ani hotspot 16,16 got " + spin.hotSpotX + "," + spin.hotSpotY);
        // Check frames differ
        boolean diff = false;
        for (int i = 0; i < spin.width * spin.height; i++) if (spin.frames[0][i] != spin.frames[3][i]) { diff = true; break; }
        assertTrue(diff, "ani frames visually distinct");

        // 3. Import ZIP with INF (UTF-16LE)
        File dest = new File(dir, "imported1");
        ImportResultAssert(dir, dest);

        // 4. Import ZIP without INF (filename matching)
        File dest2 = new File(dir, "imported2");
        ThemePackImporter.ImportResult r2 = ThemePackImporter.importZip(
                new FileInputStream(new File(dir, "纯文件映射-cursor-pack.zip")), dest2);
        assertTrue(r2.roleToFileName.containsKey("arrow") && r2.decoded.get("arrow").isAnimated(), "no-inf arrow mapped & animated");
        assertTrue(r2.roleToFileName.containsKey("hand"), "no-inf hand mapped");
        assertTrue(r2.roleToFileName.containsKey("text"), "no-inf text mapped");
        assertTrue(r2.roleToFileName.containsKey("wait"), "no-inf wait mapped");
        System.out.println("ALL TESTS PASSED");
    }

    static void ImportResultAssert(File dir, File dest) throws Exception {
        ThemePackImporter.ImportResult r = ThemePackImporter.importZip(
                new FileInputStream(new File(dir, "星澜蓝紫-cursor-pack.zip")), dest);
        assertTrue(r.packName.contains("星澜蓝紫"), "INF [Strings] SchemeName resolved: " + r.packName);
        assertTrue(r.roleToFileName.containsKey("arrow"), "INF Arrow mapped");
        assertTrue(r.roleToFileName.containsKey("hand"), "INF Hand -> hand mapped");
        assertTrue(r.roleToFileName.containsKey("text"), "INF IBeam -> text mapped");
        assertTrue(r.roleToFileName.containsKey("wait") && r.decoded.get("wait").isAnimated(), "INF Wait -> Busy.ani animated");
        assertTrue(r.roleToFileName.containsKey("all_scroll") && r.roleToFileName.containsKey("handwriting"), "INF SizeAll & NWPen mapped");
        assertTrue(r.warnings.isEmpty(), "no warnings: " + r.warnings);
    }
}
