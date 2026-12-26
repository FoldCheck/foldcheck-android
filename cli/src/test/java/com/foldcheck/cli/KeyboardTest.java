package com.foldcheck.cli;

import com.google.gson.Gson;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
import java.nio.file.*;
import java.util.*;

public class KeyboardTest {
    @Rule public TemporaryFolder tmp=new TemporaryFolder();
    static final String XML="""
        <hierarchy rotation="1"><node class="FrameLayout" package="org.app" bounds="[0,0][900,600]">
        <node class="android.widget.EditText" package="org.app" focused="true" text="private input" resource-id="amount" bounds="[20,120][300,220]"/>
        <node class="android.widget.Button" clickable="true" package="org.app" focused="false" resource-id="ok" bounds="[20,300][220,400]"/>
        </node></hierarchy>""";
    static final String RECORD="""
        Display: mDisplayId=0 (organized)
        mCurrentFocus=Window{abcdef u0 org.app/.Activity}
        mRotation=1 mDeferredRotationPauseCount=0
        mDisplayFrame=Rect(0, 0 - 900, 600)
        InsetsSource id=3 type=ime frame=[0,400][900,600] visibleFrame=[0,400][900,600] visible=true flags= sideHint=BOTTOM boundingRects=null
        mInputShown=true mIsFullscreen=false mExtractViewHidden=false
        """;
    Scan.Report check(String xml,String record,String expected)throws Exception{
        Path source=tmp.getRoot().toPath().resolve("input.xml"),ime=source.resolveSibling("input.ime");
        Files.writeString(source,xml);Files.writeString(ime,record);
        return Main.run(new String[]{"--xml",source.toString(),"--ime",ime.toString(),"--flat","--package","org.app","--density","2","--focus",expected});
    }
    @Test public void correctBoundaryAndFocusDoNotLeakValues() throws Exception{
        var result=check(XML,RECORD,"amount");
        assertEquals("clear",result.status);
        String data=new Gson().toJson(result);
        assertFalse(data.contains("private input"));assertFalse(data.contains("abcdef"));
        assertTrue(data.contains("DOCKED"));
    }
    @Test public void partialKeyboardAndUnintendedFocus() throws Exception{
        var result=check(XML,RECORD.replace("[0,400]","[0,399]"),"ok");
        assertEquals("issues",result.status);
        assertEquals(Set.of("FOCUS_CHANGED","IME_OVERLAP"),new HashSet<>(result.fixes.keySet()));
        assertTrue(result.issues.stream().allMatch(i->i.node.id.equals("ok")));
    }
    @Test public void extractTakesOverDespiteZeroInsets() throws Exception{
        String full=RECORD.replace("Fullscreen=false","Fullscreen=true").replace("[0,400]","[0,600]");
        var result=check(XML,full,"amount");
        assertEquals("issues",result.status);
        assertEquals("IME_FULLSCREEN",result.issues.get(0).code);
        assertEquals(1,result.issues.size());
        assertEquals("incomplete",check(XML,full.replace("Hidden=false","Hidden=true"),"amount").status);
    }
    @Test public void mismatchOrAmbiguityNeverLooksClear()throws Exception{
        for(String invalid:List.of("",RECORD+RECORD,RECORD.replace("app/","app2/"),RECORD.replace("Rotation=1","Rotation=0"),
                RECORD.replace("InputShown=true","InputShown=false"),RECORD.replace("[900,600]","[950,600]"),
                RECORD.replace("900, 600","800, 600"),RECORD.replace("type=ime","type=other"),
                RECORD.replace("0,400","5,400"),RECORD.replace("mExtractViewHidden","missing"))){
            assertEquals(invalid,"incomplete",check(XML,invalid,"amount").status);
        }
        for(String xml:List.of(XML.replace("focused=\"true\"",""),XML.replace("focused=\"false\"","focused=\"true\""),
                XML.replace("resource-id=\"ok\"","resource-id=\"amount\"")))
            assertEquals("incomplete",check(xml,RECORD,"amount").status);
    }
    @Test public void hiddenAndMissing()throws Exception{
        String hidden=RECORD.replace("visible=true","visible=false").replace("InputShown=true","InputShown=false");
        assertEquals("clear",check(XML,hidden,"amount").status);
        assertEquals("MISSING",check(XML,hidden,"lost").issues.get(0).code);
    }
    @Test public void followPreviousEditorWithoutNamingIt() throws Exception{
        Path before=tmp.getRoot().toPath().resolve("before.xml"),after=before.resolveSibling("after.xml");
        Files.writeString(before,XML);
        Files.writeString(after,XML.replace("focused=\"true\"","focused=\"false\""));
        String[] args={"--before",before.toString(),"--xml",after.toString(),"--keep-focus","--package","org.app","--density","2","--flat"};
        assertEquals("FOCUS_CHANGED",Main.run(args).issues.get(0).code);
        Files.writeString(after,XML);
        assertEquals("clear",Main.run(args).status);
        Files.writeString(before,XML.replace("amount",""));
        assertEquals("incomplete",Main.run(args).status);
        assertThrows(IllegalArgumentException.class,()->Main.run(new String[]{"--xml",after.toString(),"--keep-focus","--package","org.app","--density","2","--flat"}));
    }
    @Test public void landscapeRequiresEvidenceForNavigationStrip()throws Exception{
        String narrow=RECORD.replace("[900,600]","[850,600]");
        String bar="InsetsSource id=3f type=navigationBars frame=[850,0][900,600] visible=true flags= sideHint=RIGHT";
        assertEquals("incomplete",check(XML,narrow,"amount").status);
        assertEquals("clear",check(XML,narrow+bar,"amount").status);
        assertEquals("incomplete",check(XML,narrow+bar.replace("850","860"),"amount").status);
        assertEquals("incomplete",check(XML,narrow+bar.replace("true","false"),"amount").status);
        assertEquals("clear",check(XML,RECORD.replace("[0,400]","[50,400]")+bar.replace("850,0][900","0,0][50"),"amount").status);
    }
}
