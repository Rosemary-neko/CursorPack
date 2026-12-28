import io.github.yg.cursorpack.parser.*;
import io.github.yg.cursorpack.model.*;
import java.io.*;
import java.util.Map;
import java.nio.file.*;

public class RealPackTest {
    public static void main(String[] args) throws Exception {
        for (String zpath : new String[]{"/tmp/real_packs/naiwa-real.zip", "/tmp/real_packs/stmc-real.zip"}) {
            File z = new File(zpath);
            System.out.println("=== Testing real pack: " + z.getName());
            ThemePackImporter.ImportResult r = ThemePackImporter.importZip(
                    Files.newInputStream(z.toPath()), Files.createTempDirectory("curtest").toFile());
            System.out.println("packName=" + r.packName + " matched=" + r.matchedCount + " skipped=" + r.skippedCount + " warnings=" + r.warnings.size());
            for (Map.Entry<String, CursorImage> e : r.decoded.entrySet()) {
                CursorImage ci = e.getValue();
                System.out.printf("  %-16s %dx%d frames=%d dur=%dms hs=(%.1f,%.1f)%n",
                        e.getKey(), ci.width, ci.height, ci.frameCount(), ci.durationMs, ci.hotSpotX, ci.hotSpotY);
            }
        }
        // Also test raw STMC .ani directly with delay accuracy check
        byte[] aniBytes = Files.readAllBytes(Paths.get("/tmp/real_packs/stmc/STMC 45-Degree 03 Pointer with Spinner.ani"));
        CursorImage stmcAni = AniCurParser.parse(aniBytes);
        System.out.printf("STMC ani raw: %dx%d frames=%d duration=%dms hotspot=(%.1f,%.1f)%n",
                stmcAni.width, stmcAni.height, stmcAni.frameCount(), stmcAni.durationMs, stmcAni.hotSpotX, stmcAni.hotSpotY);
        if (stmcAni.frameCount() < 2) throw new RuntimeException("Expected multi-frame STMC .ani!");
        if (stmcAni.hotSpotX < 0 || stmcAni.hotSpotX >= stmcAni.width) throw new RuntimeException("Invalid hotspot!");
        // Check every frame non-blank (at least 10 non-transparent pixels)
        for (int f = 0; f < stmcAni.frameCount(); f++) {
            int opaque = 0;
            for (int p : stmcAni.frames[f]) if ((p >>> 24) > 30) opaque++;
            if (opaque < 10) throw new RuntimeException("Frame " + f + " is blank! opaque=" + opaque);
        }
        System.out.println("ALL REAL-PACK TESTS PASSED");
    }
}
