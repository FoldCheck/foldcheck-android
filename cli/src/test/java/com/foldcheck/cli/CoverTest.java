package com.foldcheck.cli;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;
import com.google.gson.Gson;
import com.foldcheck.core.Geometry.*;

public class CoverTest {
    static final String META="Physical size: 1680x1800\nOverride size: 720x1800\nPhysical density: 320\n1\nfold-[840,0,840,1800]\n3\n0:1\n1:2\n2:3\n3:1\nFolded area: 0,0,720,1800";
    @Test public void coverRequiresAgreement() {
        assertTrue(Main.infer(META,0,new Box(0,0,720,1800)).isEmpty());
        assertTrue(Main.infer(META,1,new Box(0,0,1800,720)).isEmpty());
        for(String sample:List.of(META.replace("3:1","3:2"),META.replace("3:1","3:3"),
                META.replace("0,0,720","0,0,730"),META.replace("720x1800","620x1800"),
                META.replace("Folded area:","bad"),META.replace("Override size: 720x1800\n",""),
                META.replace("320\n1\n","320\n0\n"),META.replace("0,0,720,1800","-3,0,717,1800")))
            assertNull(sample,Main.infer(sample,0,new Box(0,0,720,1800)));
        assertNull(Main.infer(META,0,new Box(0,0,1680,1800)));
        assertNull(Main.infer(META,1,new Box(0,0,720,1800)));
        assertEquals(1,Main.infer(META.replace("Override size: 720x1800\n","").replace("3:1","3:2"),0,new Box(0,0,1680,1800)).size());
    }
    static String node(String attrs,String inside){
        return "<node package='com.shop' bounds='[0,0][250,100]' "+attrs+">"+inside+"</node>";
    }
    static final String CLOCK=node("class='android.widget.TextView' text='private readout'","");
    static final String ICON=node("content-desc='private help icon'","");
    static String row(String inner){return node("clickable='true'",CLOCK+inner);}
    static Scan.Report compare(String before,String current) throws Exception {
        var b=Scan.read(ScanTest.xml(before),ScanTest.PKG,true);
        var a=Scan.read(ScanTest.xml(current),ScanTest.PKG,true);
        var r=a.report(1,null,List.of(),List.of(),b,List.of());
        a.compareActions(b,r);
        String serial=new Gson().toJson(r);
        assertFalse(serial.contains("private"));
        return r;
    }
    @Test public void reportsLostIconOnStillTappableTitle() throws Exception {
            var a=compare(row(ICON),row(""));
            assertEquals("ACTION_LABEL_LOST",a.issues.get(0).code);
            assertEquals(1,a.actionsCompared.intValue());
            assertEquals("issues",a.status);
            assertEquals(250,a.issues.get(0).node.bounds.right);
            assertEquals("clear",compare(row(ICON),row(ICON)).status);
            assertEquals("clear",compare(row(ICON),node("clickable='true' content-desc='private help icon'",CLOCK)).status);
    }
    @Test public void uniqueStableIdAndDisabled() throws Exception {
        var action=node("resource-id='save' clickable='true'","");
        var next=node("resource-id='save' clickable='true' enabled='false' text='private action'","");
        assertEquals("ACTION_DISABLED",compare(action,next).issues.get(0).code);
        assertEquals("MISSING",compare(action,CLOCK).issues.get(0).code);
        assertEquals("clear",compare(action,action).status);
    }
    @Test public void ambiguousOrScrolledActionsStayUnverified() throws Exception {
        var twice=compare(row(ICON)+row(ICON),row(""));
        assertTrue(twice.unknown.size()>0);
        assertTrue(twice.issues.stream().noneMatch(i->i.code.startsWith("ACTION_")));
        var scroll=compare(node("scrollable='true'",row(ICON)),row(""));
        assertEquals("incomplete",scroll.status);
        var current=compare(row(ICON),node("scrollable='true'",row("")));
        assertEquals("incomplete",current.status);
        assertTrue(current.issues.isEmpty());
        assertEquals("incomplete",compare(CLOCK,CLOCK).status);
    }

    @Test public void changingIdsWithAnUnchangedUniqueDescriptionPreserveAction() throws Exception {
        String a=node("resource-id='old' clickable='true'",ICON);
        String b=node("resource-id='new' clickable='true'",ICON);
        assertEquals("clear",compare(a,b).status);
        String two=row(ICON+node("content-desc='other'",""));
        assertEquals("ACTION_LABEL_LOST",compare(two,row(ICON)).issues.get(0).code);
    }
    @Test public void descriptionOnlyDisappearanceHasNoFalseCurrentLocation() throws Exception {
        var result=compare(node("clickable='true'",ICON),CLOCK);
        assertEquals("ACTION_NOT_FOUND",result.issues.get(0).code);
        assertNull(result.issues.get(0).node.bounds);
        assertFalse(new Gson().toJson(result).contains("private"));
    }

    @Test public void visibleUniqueFieldsInScrollingFormsAreComparable() throws Exception {
        var action=node("resource-id='bill' clickable='true'","");
        var scroll=node("class='android.widget.ScrollView' scrollable='true'",action);
        var pair=compare(scroll,scroll);
        assertEquals("clear",pair.status);
        assertEquals(1,pair.actionsCompared.intValue());
        assertEquals("clear",compare(scroll,action).status);
        assertEquals("incomplete",compare(scroll,CLOCK).status);
        assertEquals("incomplete",compare(action,node("scrollable='true'",CLOCK)).status);
    }
}
