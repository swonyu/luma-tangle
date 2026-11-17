import com.saleh.lumatangle.core.BoardEngine;
import com.saleh.lumatangle.core.BoardEngine.Level;
import com.saleh.lumatangle.core.BoardEngine.Tile;
import com.saleh.lumatangle.core.BoardEngine.Trace;
import com.saleh.lumatangle.core.BoardEngine.Hint;
import com.saleh.lumatangle.core.LevelCatalog;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.BitSet;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Compares the Java implementation to records exported by the unmodified Swift engine. */
public final class SwiftParityTests {
    private static int checks, levelCount, stateCount, chapterCount;
    private static void check(boolean ok, String message) {
        checks++;
        if (!ok) throw new AssertionError(message);
    }
    private static String decode(String value) {
        return new String(Base64.getDecoder().decode(value), StandardCharsets.UTF_8);
    }
    private static int[] parse(String value) {
        if (value.isEmpty()) return new int[0];
        String[] parts=value.split(","); int[] values=new int[parts.length];
        for(int i=0;i<parts.length;i++) values[i]=Integer.parseInt(parts[i]);
        return values;
    }
    private static String csv(BitSet value) {
        StringBuilder out=new StringBuilder();
        for(int i=value.nextSetBit(0);i>=0;i=value.nextSetBit(i+1)) {
            if(out.length()>0)out.append(','); out.append(i);
        }
        return out.toString();
    }
    private static String signature(Trace value) {
        List<String> segments=new ArrayList<>();
        for(BoardEngine.Segment s:value.segments) segments.add(s.index+":"+s.from+">"+s.to);
        Collections.sort(segments);
        return csv(value.litCells)+"|"+csv(value.collectedStars)+"|"+(value.goalReached?"1":"0")
                +"|"+(value.solved?"1":"0")+"|"+(value.loopDetected?"1":"0")+"|"+String.join(";",segments);
    }
    public static void main(String[] args) throws Exception {
        if(args.length!=1)throw new IllegalArgumentException("Expected exact Swift-export TSV path");
        for(String line:Files.readAllLines(Paths.get(args[0]),StandardCharsets.UTF_8)) {
            if(line.isEmpty()||line.startsWith("#"))continue;
            String[] p=line.split("\t",-1);
            if(p[0].equals("CHAPTER")) {
                int id=Integer.parseInt(p[1]); LevelCatalog.Chapter c=LevelCatalog.CHAPTERS[id-1];
                check(c.id==id && c.name.equals(decode(p[2])) && c.subtitle.equals(decode(p[3])),"chapter "+id);
                chapterCount++;
            } else if(p[0].equals("LEVEL")) {
                int id=Integer.parseInt(p[1]);Level level=LevelCatalog.level(id);
                check(level.id==id && level.chapter==Integer.parseInt(p[2]) && level.size==Integer.parseInt(p[3]),"identity "+id);
                check(level.name.equals(decode(p[4])) && level.subtitle.equals(decode(p[5])),"text "+id);
                String[] tiles=p[6].split(";");check(tiles.length==level.tiles.length,"tile count "+id);
                for(int i=0;i<tiles.length;i++) {
                    String[] t=tiles[i].split(":");Tile tile=level.tiles[i];
                    check(tile.kind.name().toLowerCase(Locale.ROOT).equals(t[0]) && tile.rotation==Integer.parseInt(t[1])
                            && tile.locked==t[2].equals("1") && (tile.group==null?"-":tile.group.toString()).equals(t[3])
                            && tile.star==t[4].equals("1"),"tile "+id+"/"+i);
                }
                check(Arrays.equals(level.initialRotations(),parse(p[7])),"initial rotations "+id);
                check(Arrays.equals(level.solution,parse(p[8])),"solution rotations "+id);
                levelCount++;
            } else if(p[0].equals("STATE")) {
                int id=Integer.parseInt(p[1]);Level level=LevelCatalog.level(id);int[] state=parse(p[3]);
                check(signature(BoardEngine.trace(level,state)).equals(p[4]),"trace "+id+"/"+p[2]);
                Hint hint=BoardEngine.hint(level,state);
                check((hint==null?"-":hint.index+":"+hint.steps).equals(p[5]),"hint "+id+"/"+p[2]);
                check(BoardEngine.isValidState(level,state),"validity "+id+"/"+p[2]);
                stateCount++;
            } else throw new AssertionError("Unknown fixture row: "+p[0]);
        }
        check(chapterCount==4 && levelCount==36 && stateCount>2304,"Incomplete Swift fixture");
        System.out.println("SwiftParityTests: "+chapterCount+" chapters, "+levelCount+" levels, "+stateCount
                +" states, "+checks+" comparisons passed; native UI not covered.");
    }
}
