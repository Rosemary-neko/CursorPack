import java.io.*;import java.nio.file.*;import io.github.yg.cursorpack.parser.*;
public class DbgInf2 { public static void main(String[] a) throws Exception {
 var r=ThemePackImporter.importZip(Files.newInputStream(Paths.get("/tmp/real_packs/naiwa-real.zip")), Files.createTempDirectory("t").toFile());
 System.out.println(r.warnings);
}}
