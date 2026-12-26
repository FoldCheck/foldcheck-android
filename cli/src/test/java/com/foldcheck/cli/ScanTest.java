package com.foldcheck.cli;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;
import com.foldcheck.core.Geometry.*;
import com.google.gson.Gson;

public class ScanTest {
    static final String PKG="com.shop";
    static final String FIELD="<node class='android.widget.EditText' package='com.shop' resource-id='com.shop:id/address' text='secret' content-desc='private' bounds='[200,40][440,98]' clickable='true'/>";
    static String xml(String contents) {
        return "<hierarchy rotation='0'><node package='com.shop' bounds='[0,0][640,1200]'>"+contents+"</node></hierarchy>";
    }
    private Scan read(String xml) throws Exception { return Scan.read(xml,PKG); }

    @Test public void packageAndPrivacyAndDensity() throws Exception {
        Scan s=read(xml(FIELD+FIELD.replace("com.shop","com.other")));
        assertEquals(1,s.nodes.size());
        assertEquals(640,s.window.width());
        String report=new Gson().toJson(s.report(2,null,List.of(new Fold(true,320,320,true)),List.of(),null,List.of()));
        assertTrue(report.contains("SEAM"));
        assertTrue(report.contains("SMALL_TARGET"));
        assertTrue(report.contains("com.shop:id/address"));
        assertFalse(report.contains("secret"));
        assertFalse(report.contains("private"));
        assertFalse(report.contains("com.other"));
    }
    @Test public void missingEvidenceCannotPass() throws Exception {
        assertThrows(Exception.class,()->read(xml(FIELD).replace("com.shop","other")));
        assertThrows(Exception.class,()->read(xml("")));
        assertThrows(Exception.class,()->read("<!DOCTYPE hierarchy [<!ENTITY x 'untrusted'>]>"+xml(FIELD)));
        assertThrows(Exception.class,()->read(xml(FIELD.replace("200,40","400,200"))));
        assertEquals("incomplete",read(xml(FIELD)).report(1,null,null,List.of(),null,List.of()).status());
    }
    @Test public void invertedOffscreenRowDoesNotDiscardTheWholeCapture() throws Exception {
        Scan s=read(xml(FIELD+FIELD.replace("200,40","200,1264").replace("440,98","440,1200")));
        assertEquals(1,s.nodes.size());
        Scan.Report report=s.report(2,null,List.of(),List.of(),null,List.of());
        assertEquals("incomplete",report.status());
        assertEquals("SMALL_TARGET",report.issues.get(0).code);
    }
    @Test public void listLongPressDoesNotMaskOrCollideWithFloatingButtons() throws Exception {
        String list="<node package='com.shop' class='androidx.recyclerview.widget.RecyclerView' long-clickable='true' bounds='[0,0][640,1100]'/>";
        Scan s=read(xml(list+FIELD));
        assertEquals(1,s.nodes.size());
        assertEquals("clear",s.report(1,null,List.of(),List.of(),null,List.of()).status());
    }
    @Test public void transitionNeedsTwoDifferentWindowStates() throws Exception {
        Scan a=read(xml(FIELD));
        Scan.Report r=a.report(1,null,List.of(),List.of(),a,List.of("com.shop:id/address"));
        r.requireTransition(a,a,"same","same");
        assertEquals("incomplete",r.status());
        Scan changed=read(xml(FIELD).replace("640,1200","720,1200"));
        Scan.Report moved=changed.report(1,null,List.of(),List.of(),a,List.of("com.shop:id/address"));
        moved.requireTransition(a,changed,"same","same");
        assertEquals("clear",moved.status());
    }
    @Test public void stateComparedByExplicitUniqueIdOnly() throws Exception {
        Scan before=read(xml(FIELD));
        Scan after=read(xml(FIELD.replace("secret","")));
        List<String> tracked=List.of("com.shop:id/address");
        assertEquals("clear",before.report(1,null,List.of(),tracked,before,tracked).status());
        assertEquals("STATE_CHANGED",after.report(1,null,List.of(),tracked,before,tracked).issues.get(0).code);
        assertEquals("MISSING",after.report(1,null,List.of(),List.of("pay"),null,List.of()).issues.get(0).code);
        assertEquals("incomplete",after.report(1,null,List.of(),tracked,read(xml(FIELD+FIELD)),tracked).status());
        Scan password=read(xml(FIELD.replace("clickable","password")));
        assertEquals("incomplete",password.report(1,null,List.of(),tracked,before,tracked).status());
    }
    @Test public void distinguishUnobservedSignalAndRotateEmulatorHinge() {
        assertNull(Main.emulatorFolds("null","2",0,640,1200));
        assertNull(Main.emulatorFolds("fold-[300,0,300,1200]","null",0,640,1200));
        assertTrue(Main.emulatorFolds("fold-[300,0,300,1200]","3",0,640,1200).isEmpty());
        Fold half=Main.emulatorFolds("fold-[300,0,300,1200]","2",1,640,1200).get(0);
        assertFalse(half.vertical);
        assertEquals(340,half.start);
        assertEquals(340,half.end);
    }

    @Test public void composeLabelAndButtonAreOneSeamButNeverMergeIndependentActions() throws Exception {
        String widget="<node package='com.shop' class='%s' bounds='[5,10][635,410]'>"+
            "<node package='com.shop' class='android.view.View' clickable='true' bounds='[30,50][600,160]'>"+
            "<node package='com.shop' class='android.widget.TextView' text='buy' bounds='[280,66][360,140]' clickable='%s'/>"+
            "<node package='com.shop' class='android.widget.Button' bounds='[30,60][600,150]'/>"+
            "</node></node>";
        for(String kind:List.of("androidx.compose.ui.platform.ComposeView","android.widget.FrameLayout"))
            for(boolean extra:List.of(false,true)) {
                Scan page=read(xml(widget.formatted(kind,extra)));
                var report=page.report(2f,null,List.of(new Fold(true,320,320,true)),List.of(),null,List.of());
                assertEquals(kind.endsWith("ComposeView")&&!extra?1:2,
                    report.issues.stream().filter(i->i.code.equals("SEAM")).count());
            }
    }

    @Test public void compoundReadoutGroupsItsTextOnlyWhenParentCoversTheSameSeam() throws Exception {
        String panel="<node package='com.shop' class='androidx.compose.ui.platform.ComposeView' bounds='[0,0][640,1200]'>"+
            "<node package='com.shop' class='android.view.View' clickable='true' bounds='[20,20][540,400]'>"+
            "<node package='com.shop' class='android.widget.ProgressBar' bounds='[150,50][450,350]'/>"+
            "<node package='com.shop' class='android.widget.TextView' text='12' bounds='[170,60][316,150]'/>"+
            "<node package='com.shop' class='android.widget.TextView' text='3' bounds='[300,150][590,250]'/>"+
            "</node></node>";
        var page=read(xml(panel));
        var report=page.report(2f,null,List.of(new Fold(true,205,205,true),new Fold(true,550,570,true)),List.of(),null,List.of());
        assertEquals(2,report.issues.size());
        assertEquals("SEAM",report.issues.get(0).code);
        assertEquals(1,report.groupedLabels.size());
        assertEquals(170,report.groupedLabels.get(0).node.bounds.left);
        assertTrue(report.issues.get(0).node.interactive);
        assertEquals("HINGE",report.issues.get(1).code);
        assertFalse(report.issues.get(1).node.interactive);
    }
}
