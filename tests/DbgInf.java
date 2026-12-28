import java.io.*;import java.util.*;import io.github.yg.cursorpack.parser.*;
public class DbgInf {
 public static void main(String[] a) throws Exception {
  Map<String,InfParser.Section> s=InfParser.parse(new FileInputStream("/tmp/real_packs/naiwa/右键安装.inf"));
  System.out.println("sections="+s.keySet());
  Map<String,String> e=InfParser.findCursorEntries(s);
  for(Map.Entry<String,String> x:e.entrySet()) System.out.println("  "+x.getKey()+" -> "+x.getValue());
 }
}
