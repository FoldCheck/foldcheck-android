package com.foldcheck.cli;

import java.util.*;
import java.nio.file.*;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class EdgeTest {
    @Rule public TemporaryFolder dir=new TemporaryFolder();
    String row(int y,int bottom,String title){
        String box=" package='com.shop' bounds='[10,"+y+"][610,"+bottom+"]'";
        return "<node class='android.view.View' clickable='true'"+box+"><node class='android.widget.TextView'"+box+" text='"+title+"'/></node>";
    }
    String screen(String rows){
        return ScanTest.xml("<node package='com.shop' class='androidx.compose.ui.platform.ComposeView' bounds='[0,0][640,1200]'>"
            +"<node package='com.shop' class='android.view.View' scrollable='true' bounds='[10,0][610,1100]'>"+rows+"</node></node>"
            +"<node package='com.shop' class='android.view.View' resource-id='android:id/navigationBarBackground' bounds='[0,1100][640,1200]'/>");
    }
    String initial(){return screen(row(500,720,"red")+row(740,1040,"blue")+row(1060,1148,"Private message"));}
    String moved(){return screen(row(200,420,"red")+row(440,740,"blue")+row(760,1000,"Private message"));}
    JsonObject check(String a,String b,String...more)throws Exception{
        Path d=dir.getRoot().toPath();
        Files.writeString(d.resolve("top.xml"),a);
        Files.writeString(d.resolve("next.xml"),b);
        var args=new ArrayList<>(List.of("--package","com.shop","--density","2","--xml",d.resolve("top.xml").toString(),
                "--edge-after",d.resolve("next.xml").toString()));
        if(more.length==0)args.add("--flat");else args.addAll(List.of(more));
        String raw=new Gson().toJson(Main.run(args.toArray(String[]::new)));
        assertFalse(raw.contains("Private message"));
        return new Gson().fromJson(raw,JsonObject.class);
    }
    String verdict(JsonObject r){return r.getAsJsonArray("edgeChecks").get(0).getAsJsonObject().get("result").getAsString();}
    @Test public void oneButtonTwoRiskCodesOneFollowUp()throws Exception{
        var r=check(initial(),moved());
        assertEquals("EXPOSED",verdict(r));
        assertEquals("issues",r.get("status").getAsString());
        assertEquals(2,r.getAsJsonArray("issues").size());
        assertEquals(1,r.getAsJsonArray("edgeChecks").size());
    }
    @Test public void unchangedLocationNeverClears()throws Exception{
        assertEquals("PERSISTS",verdict(check(initial(),initial())));
    }
    @Test public void zeroRiskHasNoUnverifiedTargets()throws Exception{
        var r=check(moved(),moved());
        assertEquals("clear",r.get("status").getAsString());
        assertEquals(0,r.getAsJsonArray("edgeChecks").size());
    }
    @Test public void unstableOrWrongLabelsMustStayOpen()throws Exception{
        for(String changed:List.of(moved().replace("blue","not blue"),moved().replace("Private message","new"),
                moved().replace("red","blue"),moved().replace("[10,760]","[10,757]"),
                moved().replace("clickable='true'","clickable='false'"),moved().replace("text='red'","password='true' text='red'"))){
            var result=check(initial(),changed);
            assertEquals("UNKNOWN",verdict(result));
            assertEquals("incomplete",result.get("status").getAsString());
        }
    }
    @Test public void otherWindowOrBarIsNotEvidence()throws Exception{
        for (String changed:List.of(moved().replace("rotation='0'","rotation='1'"),moved().replace("[0,1100]","[0,1099]"),
                    moved().replace("[640,1200]","[640,1201]"))){
            assertEquals("UNKNOWN",verdict(check(initial(),changed)));
        }
    }
    @Test public void notExposedIfStillSmallOrCrossingFold()throws Exception{
        assertNotEquals("EXPOSED",verdict(check(initial(),moved().replace("[610,1000]","[610,780]"))));
        assertNotEquals("EXPOSED",verdict(check(initial(),moved(),"--fold","h:820:820")));
    }
    @Test public void onlyInertButtonChildrenOnTheEdgeMayUseParentBounds()throws Exception{
        String role="<node class='android.widget.Button' package='com.shop' bounds='[0,0][0,0]' />";
        String withRole=initial().replace("text='Private message'/>","text='Private message'/>"+role);
        JsonObject r=check(withRole,moved());
        assertEquals("EXPOSED",verdict(r));
        assertEquals(1,r.get("edgeInertRoles").getAsInt());
        for(String extra:List.of("clickable='true'","focusable='true'","text='save'","resource-id='action'","password='true'")){
            String bad=withRole.replace(role,role.replace(" />"," "+extra+" />"));
            assertEquals("UNKNOWN",verdict(check(bad,moved())));
        }
        assertEquals("UNKNOWN",verdict(check(initial().replace("text='red'/>","text='red'/>"+role),moved())));
    }
    @Test public void duplicateOrReorderedRowsDoNotIdentifyTheControl()throws Exception{
        for(String changed:List.of(moved().replace("text='red'","text='Private message'"),
                moved().replace("text='red'","text='swap'").replace("text='blue'","text='red'").replace("text='swap'","text='blue'"),
                moved().replace("text='red'","text='red' selected='true'").replace("[10,440]","[10,435]"))){
            assertEquals("UNKNOWN",verdict(check(initial(),changed)));
        }
    }
    @Test public void liveWaitRejectsBadDelayAndReplay()throws Exception {
        for (String arg:List.of("0","61","-1","bad","5")){
            assertThrows(IllegalArgumentException.class,()->Main.run(new String[]{"--package","com.shop","--xml","unused.xml","--flat","--density","2","--edge-wait",arg}));
        }
    }
    @Test(expected=IllegalArgumentException.class) public void cannotMixModes()throws Exception{
        check(initial(),moved(),"--flat","--reveal",dir.getRoot().toPath().resolve("next.xml").toString());
    }
}
