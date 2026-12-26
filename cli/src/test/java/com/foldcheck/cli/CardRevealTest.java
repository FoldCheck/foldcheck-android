package com.foldcheck.cli;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import java.nio.file.*;
import static org.junit.Assert.*;
import com.google.gson.Gson;

public class CardRevealTest {
    @Rule public TemporaryFolder tmp=new TemporaryFolder();
    String row(int y,int end,String text){
        String box="package='com.shop' bounds='[10,"+y+"][610,"+end+"]'";
        return "<node class='android.view.View' clickable='true' "+box+"><node class='android.widget.TextView' "+box+" text='"+text+"'/></node>";
    }
    String frame(String body){
        return ScanTest.xml("<node package='com.shop' class='androidx.compose.ui.platform.ComposeView' bounds='[0,0][640,1200]'>"
            +"<node package='com.shop' class='android.view.View' scrollable='true' bounds='[10,20][610,810]'>"+body+"</node></node>");
    }
    Scan.Report compare(String a,String b,String... extra) throws Exception {
        Path start=tmp.getRoot().toPath().resolve("start.xml"),next=start.resolveSibling("next.xml");
        Files.writeString(start,frame(a));
        Files.writeString(next,frame(b));
        var argv=new java.util.ArrayList<>(java.util.List.of("--xml",start.toString(),"--density","2","--flat","--package","com.shop","--reveal",next.toString()));
        argv.addAll(java.util.List.of(extra));
        return Main.run(argv.toArray(String[]::new));
    }
    @Test public void completeAnonymousRowsMeasureClippedCard()throws Exception{
        var r=compare(row(300,510,"anchor")+row(760,810,"Private"),row(100,310,"anchor")+row(560,780,"Private"));
        assertEquals("clear",r.status);
        assertEquals(1,r.revealedTargets.size());
        assertFalse(new Gson().toJson(r).contains("Private"));
    }
    @Test public void missingOrMismatchedProofCannotClear()throws Exception{
        String a=row(300,510,"anchor")+row(760,810,"Private"),b=row(100,310,"anchor"),c=row(560,780,"Private");
        for(String s:new String[]{c,b+row(560,780,"other"),b+row(559,780,"Private"),b+row(560,620,"Private"),
            b+row(330,451,"anchor")+c,b+row(340,450,"Private")+c,b+c.replace("text=","password='true' text=")}){
            assertTrue(s,compare(a,s).issues.stream().anyMatch(i->i.code.equals("SMALL_TARGET")));
        }
    }
    @Test public void upperEdgeNeedsConsistentDownwardMovementAndSuffix()throws Exception{
        String a=row(20,74,"Tail")+row(108,310,"Anchor");
        String full=row(68,324,"Tail").replace("text='Tail'/>","text='Private'/><node package='com.shop' class='android.widget.TextView' bounds='[12,211][550,259]' text='Tail'/>");
        String anchor=row(358,560,"Anchor");
        var r=compare(a,full+anchor);
        assertEquals("clear",r.status);
        assertEquals(1,r.revealedTargets.size());
        assertFalse(new Gson().toJson(r).contains("Private"));
        for(String s:new String[]{full,full+row(357,559,"Anchor"),full.replace("Tail","other")+anchor,
                row(235,324,"Tail")+anchor,full+anchor+row(590,740,"Tail")}){
            assertTrue(s,compare(a,s).issues.stream().anyMatch(i->i.code.equals("SMALL_TARGET")));
        }
    }
    @Test public void revealCannotChangeSystemBarOrPutFullTargetUnderIt()throws Exception{
        String bar="<node package='com.shop' resource-id='android:id/navigationBarBackground' class='android.view.View' bounds='[0,730][640,1200]'/>";
        String a=row(300,510,"Anchor")+row(760,810,"Private")+bar;
        String b=row(100,310,"Anchor")+row(560,780,"Private");
        for(String s:new String[]{b,b+bar,b+bar.replace("730","920")})
            assertTrue(compare(a,s,"--check-nav-bar").issues.stream().anyMatch(i->i.code.equals("SMALL_TARGET")));
    }
    private String tail(String row) {
        return row.replace("</node>", "<node package='com.shop' class='android.widget.TextView' bounds='[12,100][24,120]' text='Tail'/></node>");
    }
    @Test public void repeatedSuffixRequiresAnotherMovingRowAtOppositeEdge()throws Exception{
        String first=row(20,74,"Tail")+tail(row(108,310,"Anchor"))+row(522,732,"Peer");
        String moved=tail(row(68,324,"Private"))+tail(row(358,560,"Anchor"));
        assertEquals("clear",compare(first,moved+row(772,810,"Peer")).status);
        for(String edge:new String[]{"",row(771,810,"Peer"),row(772,810,"Other"),row(772,809,"Peer"),
                row(772,810,""),row(772,810,"Peer").replace("text=","password='true' text=")}){
            assertEquals("issues",compare(first,moved+edge).status);
        }
    }
}
