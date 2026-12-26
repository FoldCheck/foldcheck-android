package com.foldcheck.cli;

import com.google.gson.Gson;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import java.nio.file.*;
import java.util.*;
import static org.junit.Assert.*;
import static com.foldcheck.cli.ContinuityTest.*;

public class ResumeTest {
    @Rule public TemporaryFolder tmp=new TemporaryFolder();
    static final String ANCHOR=text("Private hobby");
    static final String DEFAULT=text("Home")+text("More");
    static String xml0(String body){return xml(body).replace("<hierarchy>","<hierarchy rotation=\"0\">");}
    Scan.Report check(String prev,String initial,String actual,String...opts)throws Exception{
        Path d=tmp.getRoot().toPath();
        Files.writeString(d.resolve("initial.xml"),xml0(initial));
        Files.writeString(d.resolve("prev.xml"),xml0(prev));
        Files.writeString(d.resolve("after.xml"),xml0(actual));
        var args=new ArrayList<>(List.of("--xml",d.resolve("after.xml").toString(),"--before",d.resolve("prev.xml").toString(),
            "--package","org.app","--density","1","--flat","--restore-start",d.resolve("initial.xml").toString()));
        args.addAll(opts.length==0?List.of("--detail-at","50,50"):List.of(opts));
        return Main.run(args.toArray(String[]::new));
    }
    @Test public void lostExtraInformationRequiresMatchingDefault()throws Exception{
        var r=check(ANCHOR,DEFAULT,DEFAULT);
        assertEquals("DEFAULT_PAGE",r.detail.result());
        assertEquals(1,r.issues.stream().filter(i->i.code.equals("STATE_RESET")).count());
        assertFalse(new Gson().toJson(r).contains("Private"));
        assertFalse(new Gson().toJson(r).contains("More"));
        assertEquals("UNKNOWN",check(ANCHOR,DEFAULT,text("Home")+text("Unrelated")).detail.result());
    }
    @Test public void listCopyOfTitleDoesNotProveReading()throws Exception{
        String page=list(DetailTest.card(ANCHOR)+DetailTest.card(text("Another item")));
        assertEquals("DEFAULT_PAGE",check(ANCHOR,page,page).detail.result());
        assertEquals("RETAINED",check(ANCHOR,page,page+ANCHOR).detail.result());
    }
    @Test public void ordinaryResizeCanMoveTheMarker()throws Exception{
        var r=check(ANCHOR,DEFAULT,ANCHOR.replace("[0,0][300,100]","[20,22][250,87]"));
        assertEquals("RETAINED",r.detail.result());
        assertEquals("clear",r.status);
    }
    @Test public void ambiguousOrWeakReferenceCannotPass()throws Exception{
        for(var r:List.of(check(ANCHOR+ANCHOR,DEFAULT,DEFAULT),check(ANCHOR,DEFAULT,ANCHOR+ANCHOR),
              check(ANCHOR,ANCHOR+DEFAULT,ANCHOR),check(ANCHOR,text("Only"),text("Only")),
              check(field("Private hobby",""),DEFAULT,DEFAULT),
              check(ANCHOR,DEFAULT,DEFAULT.replace("TextView","Button")),
              check(ANCHOR,DEFAULT,DEFAULT.replace("text=\"More\"","text=\"More\" selected=\"true\"")))){
            assertEquals("incomplete",r.status);
            assertEquals("UNKNOWN",r.detail.result());
            assertTrue(r.issues.stream().noneMatch(i->i.code.equals("STATE_RESET")));
        }
    }
    @Test public void unlabeledOrDisabledActionsCanDistinguishDifferentPages()throws Exception {
        String go=wrap("Button","clickable=\"true\" resource-id=\"continue\" enabled=\"true\"","");
        for(String other:List.of("",go.replace("continue","cancel"),go.replace("enabled=\"true","enabled=\"false"))){
            assertEquals("UNKNOWN",check(ANCHOR,DEFAULT+go,DEFAULT+other).detail.result());
        }
        assertEquals("DEFAULT_PAGE",check(ANCHOR,DEFAULT+go,DEFAULT+go).detail.result());
    }
    @Test public void hiddenDescendantsDoNotProveSelectionOrExposeText()throws Exception {
        String hidden=wrap("View","visible-to-user=\"false\"",ANCHOR);
        var report=check(ANCHOR,DEFAULT,DEFAULT+hidden);
        assertEquals("DEFAULT_PAGE",report.detail.result());
        assertFalse(new Gson().toJson(report).contains("Private"));
    }
    @Test public void rejectDifferentDestinationRotationOrWindow()throws Exception {
        for(String initial:List.of(xml0(DEFAULT).replace("rotation=\"0","rotation=\"1"),
                xml0(DEFAULT).replace("[300,100]","[299,100]"))){
            check(ANCHOR,DEFAULT,DEFAULT);
            Path d=tmp.getRoot().toPath();
            Files.writeString(d.resolve("initial.xml"),initial);
            var r=Main.run(new String[]{"--xml",d.resolve("after.xml").toString(),"--before",d.resolve("prev.xml").toString(),
                "--package","org.app","--density","1","--flat","--restore-start",d.resolve("initial.xml").toString(),"--detail-at","50,50"});
            assertEquals("UNKNOWN",r.detail.result());
            assertTrue(r.issues.stream().noneMatch(i->i.code.equals("STATE_RESET")));
        }
    }
    @Test(expected=IllegalArgumentException.class) public void restoreRequiresPoint()throws Exception{
        check(ANCHOR,DEFAULT,DEFAULT,"--keep-detail");
    }
}
