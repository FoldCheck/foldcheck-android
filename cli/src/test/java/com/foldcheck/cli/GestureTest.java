package com.foldcheck.cli;

import com.google.gson.Gson;
import java.nio.file.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class GestureTest {
    @Rule public TemporaryFolder tmp=new TemporaryFolder();
    static final String DRAG="<node package='com.shop' class='android.widget.HorizontalScrollView' scrollable='true' bounds='[0,64][640,240]'/>";
    static final String BUTTON="<node package='com.shop' class='android.widget.Button' clickable='true' text='Secret' bounds='[0,1080][160,1190]'/>";
    static final String FRAME="""
        Display: mDisplayId=0 (organized)
        mCurrentFocus=Window{cd34 u0 com.shop/.PrivateScreen}
        mSystemGestureExclusion=SkRegion()
        DisplayFrames w=640 h=1200 r=0
        InsetsSource id=a0001 type=navigationBars frame=[0,1150][640,1200] visible=true flags= sideHint=BOTTOM boundingRects=null
        InsetsSource id=a0004 type=systemGestures frame=[0,0][60,1200] visible=true flags= sideHint=LEFT boundingRects=null
        InsetsSource id=a0024 type=systemGestures frame=[580,0][640,1200] visible=true flags= sideHint=RIGHT boundingRects=null
        InsetsSource id=a0005 type=mandatorySystemGestures frame=[0,1150][640,1200] visible=true flags= sideHint=BOTTOM boundingRects=null
        InsetsSource id=a0006 type=tappableElement frame=[0,0][0,0] visible=true flags= sideHint=NONE boundingRects=null
        InsetsSource id=3 type=ime frame=[0,0][0,0] visible=false flags= sideHint=NONE boundingRects=null
        """;
    static final String KEYS=FRAME.replace("[0,0][60,1200]","[0,0][0,0]").replace("[580,0][640,1200]","[0,0][0,0]")
        .replace("sideHint=LEFT","sideHint=NONE").replace("sideHint=RIGHT","sideHint=NONE")
        .replace("tappableElement frame=[0,0][0,0] visible=true flags= sideHint=NONE","tappableElement frame=[0,1150][640,1200] visible=true flags= sideHint=BOTTOM");
    Scan.Report check(String frame,String xml)throws Exception{
        Path dir=tmp.getRoot().toPath();
        Files.writeString(dir.resolve("ui.xml"),ScanTest.xml(xml));
        Files.writeString(dir.resolve("window"),frame);
        return Main.run(new String[]{"--package","com.shop","--xml",dir.resolve("ui.xml").toString(),"--flat","--density","2","--gesture-frame",dir.resolve("window").toString()});
    }
    @Test public void dragIsDifferentFromTap() throws Exception {
        var r=check(FRAME,DRAG+BUTTON);
        assertTrue(r.unknown.toString(),r.unknown.isEmpty());
        assertEquals(2,r.issues.size());
        assertEquals("BACK_GESTURE",r.issues.get(0).code);
        assertEquals("GESTURE_BAR",r.issues.get(1).code);
        String out=new Gson().toJson(r);
        assertFalse(out.contains("Secret")||out.contains("PrivateScreen")||out.contains("cd34"));
        var three=check(KEYS,DRAG+BUTTON);
        assertEquals(1,three.issues.size());
        assertEquals("NAV_BAR",three.issues.get(0).code);
    }
    @Test public void onlyEnabledDraggableSurfaces()throws Exception{
        for(String surface:new String[]{DRAG.replace("true","false"),DRAG.replace("scrollable","enabled").replace("true","false"),DRAG.replace("0,64][640","60,64][580"),DRAG.replace("HorizontalScrollView","ScrollView"),""}){
            assertEquals("clear",check(FRAME,surface+BUTTON.replace("1080","280").replace("1190","390")).status);
        }
        var r=check(FRAME,DRAG.replace("HorizontalScrollView","SeekBar").replace("scrollable='true'","")+BUTTON);
        assertEquals("BACK_GESTURE",r.issues.get(0).code);
    }
    @Test public void ambiguousOrStaleFrameNeverPasses()throws Exception{
        for(String f:new String[]{"", FRAME+FRAME,FRAME.replace("r=0","r=1"),FRAME.replace("com.shop","com.shop2"),
            FRAME.replace("w=640","w=1280"),FRAME.replace("id=a0006","id=b0006"),FRAME.replace("a0024","a0004"),
            FRAME.replace("SkRegion()","SkRegion((0,0,80,120))"),FRAME.replace("ime frame=[0,0][0,0] visible=false","ime frame=[0,900][640,1200] visible=true"),
            FRAME.replace("580,0","700,0"),FRAME.replace("sideHint=RIGHT","sideHint=LEFT"),FRAME.replace("navigationBars","systemBars"),
            FRAME.replace("visible=true","visible=false"),FRAME.replace("a0004","a00ff")}){
            var r=check(f,DRAG+BUTTON);
            assertFalse(f,r.unknown.isEmpty());
            assertTrue(r.issues.isEmpty());
        }
    }
    @Test public void missingExclusionsOnlyAllowedForButtonMode()throws Exception{
        String key="mSystemGestureExclusion=SkRegion()";
        assertTrue(check(KEYS.replace(key,""),DRAG+BUTTON).unknown.isEmpty());
        assertFalse(check(FRAME.replace(key,""),DRAG+BUTTON).unknown.isEmpty());
    }
    @Test public void noConflictOrMaskedEvidence()throws Exception{
        String bar="<node package='com.shop' resource-id='android:id/navigationBarBackground' bounds='[0,1150][640,1200]'/>";
        assertTrue(check(FRAME,BUTTON+bar).unknown.isEmpty());
        assertFalse(check(FRAME,BUTTON+bar.replace("1150","1100")).unknown.isEmpty());
        var x=check("",BUTTON.replace("160,1190","32,1190"));
        assertEquals("SMALL_TARGET",x.issues.get(0).code);
    }
    private String scroll(String other){
        return "<node package='com.shop' class='androidx.compose.ui.platform.ComposeView' bounds='[0,0][640,1200]'>"
          +"<node package='com.shop' class='android.view.View' scrollable='true' bounds='[0,56][640,500]'>"
          +"<node package='com.shop' class='android.view.View' clickable='true' bounds='[0,60][140,170]'/>"+other+"</node></node>";
    }
    @Test public void inferOnlyUnambiguousComposeRows()throws Exception{
        String next="<node package='com.shop' class='android.view.View' clickable='true' bounds='[155,60][280,170]'/>";
        var horizontal=check(FRAME,scroll(next));
        assertEquals("BACK_GESTURE",horizontal.issues.get(0).code);
        assertEquals("clear",check(FRAME,scroll(next.replace("[155,60][280,170]","[0,184][140,300]"))).status);
        assertEquals("incomplete",check(FRAME,scroll("")).status);
        assertEquals("incomplete",check(FRAME,scroll(next.replace("[155,60][280,170]","[180,210][340,325]"))).status);
        assertEquals("clear",check(KEYS,scroll("")).status);
    }
    @Test public void mandatoryMayExtendBeyondTheIndicator()throws Exception{
        String larger=FRAME.replace("mandatorySystemGestures frame=[0,1150]", "mandatorySystemGestures frame=[0,1120]");
        var risk=check(larger,BUTTON.replace("1080","1030").replace("1190","1140"));
        assertEquals("GESTURE_BAR",risk.issues.get(0).code);
        assertTrue(risk.unknown.isEmpty());
    }
    @Test public void returnsWhichEdgeButNotControlText()throws Exception{
        var left=check(FRAME,DRAG.replace("640,240","320,240")+BUTTON);
        var out=new Gson().toJsonTree(left).getAsJsonObject().getAsJsonObject("gestures");
        var item=out.getAsJsonArray("targets").get(0).getAsJsonObject();
        assertTrue(item.get("left").getAsBoolean());
        assertFalse(item.get("right").getAsBoolean());
        var span=item.getAsJsonObject("outsideBack");
        assertEquals(60,span.get("left").getAsInt());
        assertEquals(320,span.get("right").getAsInt());
        var narrow=check(FRAME,DRAG.replace("640,240","50,240")+BUTTON);
        assertFalse(new Gson().toJson(narrow).contains("outsideBack"));
    }
    @Test public void checkBothFramesAndRejectAChangedNavigationMode()throws Exception{
        Path dir=tmp.getRoot().toPath();
        check(FRAME,DRAG+BUTTON);
        Path more=dir.resolve("more");
        Files.writeString(more,KEYS);
        var args=new String[]{"--package","com.shop","--xml",dir.resolve("ui.xml").toString(),"--flat","--density","2",
            "--gesture-frame",dir.resolve("window").toString(),"--edge-after",dir.resolve("ui.xml").toString(),"--gesture-after",more.toString()};
        assertEquals("incomplete",Main.run(args).status);
        assertThrows(IllegalArgumentException.class,()->Main.run(java.util.Arrays.copyOf(args,args.length-2)));
        assertThrows(IllegalArgumentException.class,()->Main.run(new String[]{"--package","com.shop","--xml","x","--flat","--density","2","--gestures"}));
    }
    @Test public void invalidFrameRetainsEarlierXmlWarning()throws Exception{
        String bar="<node package='com.shop' resource-id='android:id/navigationBarBackground' bounds='[0,1150][640,1200]'/>";
        var r=check("",BUTTON+bar);
        assertEquals("incomplete",r.status);
        assertEquals("NAV_BAR",r.issues.get(0).code);
    }
    private static final String SURFACE="<node package='com.shop' class='android.view.View' clickable='true' bounds='[0,70][640,1000]'/>";
    @Test public void unresolvedLargeLeafDoesNotGetAnAllClear()throws Exception{
        var unknown=check(FRAME,SURFACE);
        assertEquals("incomplete",unknown.status);
        assertTrue(unknown.issues.isEmpty());
        assertEquals("clear",check(FRAME,SURFACE.replace("1000","180")).status);
        String container=SURFACE.replace("/>",">")+BUTTON.replace("1080","220").replace("1190","360")+"</node>";
        assertEquals("clear",check(FRAME,container).status);
    }
    @Test public void confirmTheSurfaceAtAPointAndKeepUnseenContentUnknown()throws Exception{
        Path dir=tmp.getRoot().toPath();
        check(FRAME,SURFACE);
        var args=new String[]{"--package","com.shop","--xml",dir.resolve("ui.xml").toString(),"--flat","--density","2",
            "--gesture-frame",dir.resolve("window").toString(),"--drag-at","300,300"};
        var r=Main.run(args);
        assertEquals("BACK_GESTURE",r.issues.get(0).code);
        assertEquals("incomplete",r.status);
        args[args.length-1]="300,1000";
        assertTrue(Main.run(args).issues.isEmpty());
        assertEquals("incomplete",Main.run(args).status);
        check(FRAME,SURFACE+SURFACE);
        args[args.length-1]="300,300";
        assertTrue(Main.run(args).issues.stream().noneMatch(i->i.code.equals("BACK_GESTURE")));
        assertThrows(IllegalArgumentException.class,()->Main.run(new String[]{"--xml","x","--package","com.shop","--flat","--density","2","--drag-at","0,0"}));
    }
}
