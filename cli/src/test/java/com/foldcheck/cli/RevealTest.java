package com.foldcheck.cli;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import java.nio.file.*;
import static org.junit.Assert.*;
import com.google.gson.Gson;

public class RevealTest {
    @Rule public TemporaryFolder tmp=new TemporaryFolder();
    private static final String FRAME="<node class='android.widget.ScrollView' scrollable='true' package='com.shop' bounds='[0,100][640,800]'>%s</node>";
    private static String target(String id,String box){
        return "<node class='android.widget.Button' resource-id='"+id+"' clickable='true' text='private label' package='com.shop' bounds='"+box+"'/>";
    }
    private static final String FOLD=FRAME.formatted(target("save","[100,762][210,800]"));
    private static final String FULL=FRAME.formatted(target("save","[100,480][210,580]"));
    private Scan.Report compare(String a,String b) throws Exception {
        Path start=tmp.getRoot().toPath().resolve("start.xml"),next=start.resolveSibling("next.xml");
        Files.writeString(start,ScanTest.xml(a));
        Files.writeString(next,ScanTest.xml(b));
        return Main.run(new String[]{"--xml",start.toString(),"--density","2","--flat","--package","com.shop","--reveal",next.toString()});
    }
    @Test public void confirmsFullTargetAndPreservesFirstPosition() throws Exception {
        var result=compare(FOLD,FULL);
        assertEquals("clear",result.status);
        assertFalse(result.fixes.containsKey("SMALL_TARGET"));
        var json=new Gson().toJson(result);
        assertFalse(json.contains("private label"));
        assertTrue(json.contains("revealedTargets") && json.contains("762") && json.contains("480"));
    }
    @Test public void rejectsUnprovenOrConflictingMatches() throws Exception {
        for(String b:new String[]{FOLD,FULL.replace("580","555"),FULL.replace("save","cancel"),
            FULL.replace("[100,480]","[101,480]"),FULL.replace("private label","changed"),
            FULL.replace("ScrollView","RecyclerView"),FULL.replace("true","false"),
            FULL.replace("580","800"),FRAME.formatted(target("save","[100,480][210,580]")+target("save","[100,240][210,340]")),
            FRAME.formatted(target("save","[100,480][210,580]")+target("pay","[100,480][210,580]"))}){
            assertEquals(b,"SMALL_TARGET",compare(FOLD,b).issues.get(0).code);
        }
        assertEquals("SMALL_TARGET",compare(FOLD.replace("800]'/","792]'/"),FULL).issues.get(0).code);
    }
    @Test public void alsoChecksHorizontalClipping() throws Exception {
        String frame=FRAME.replace("widget.ScrollView","widget.HorizontalScrollView");
        var result=compare(frame.formatted(target("save","[0,200][16,315]")),frame.formatted(target("save","[45,200][145,315]")));
        assertEquals("clear",result.status);
    }

    private String row(String label,int a,int b){
        return "<node class='android.widget.LinearLayout' package='com.shop' clickable='true' bounds='[0,"+a+"][640,"+b+"]'>"+
                "<node class='android.widget.TextView' package='com.shop' resource-id='android:id/title' text='private "+label+
                "' bounds='[40,"+(a+2)+"][250,"+(b-2)+"]'/></node>";
    }
    private String list(String rows){
        return FRAME.formatted("<node class='androidx.recyclerview.widget.RecyclerView' package='com.shop' scrollable='false' bounds='[0,100][640,800]'>"+rows+"</node>");
    }
    @Test public void anonymousPreferenceNeedsTwoWitnessesAtSameOffset() throws Exception{
        String a=row("one",100,155)+row("two",160,270)+row("three",270,380);
        String b=row("one",200,310)+row("two",315,425)+row("three",425,535);
        var report=compare(list(a),list(b));
        assertEquals("clear",report.status);
        assertNotNull(report.revealedTargets);
        assertFalse(new Gson().toJson(report).contains("private"));
        for(String changed:new String[]{b.replace("three","another"),b.replace("three","one"),
              b.replace("one","other"),b.replace("640,535","640,536"),b.replace("640,310","640,311"),
              b.replace("android:id/title","other")})
            assertEquals("SMALL_TARGET",compare(list(a),list(changed)).issues.get(0).code);
        assertEquals("SMALL_TARGET",compare(list(a),list(b).replace("scrollable='false'","scrollable='true'")).issues.get(0).code);
    }
}
