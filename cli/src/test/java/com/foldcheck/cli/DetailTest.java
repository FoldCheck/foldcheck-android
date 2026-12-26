package com.foldcheck.cli;

import com.google.gson.Gson;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
import static com.foldcheck.cli.ContinuityTest.*;
import java.nio.file.*;
import java.util.*;

public class DetailTest {
    @Rule public TemporaryFolder tmp=new TemporaryFolder();
    static String card(String body){return wrap("View","clickable=\"true\"",wrap("View","",body));}
    static String item=text("Private Subject")+text("Private Author");
    Scan.Report inspect(String a,String b,String... opts)throws Exception{
        Path dir=tmp.getRoot().toPath();
        Files.writeString(dir.resolve("before.xml"),xml(a));
        Files.writeString(dir.resolve("after.xml"),xml(b));
        var args=new ArrayList<>(List.of("--package","org.app","--flat","--density","1",
            "--before",dir.resolve("before.xml").toString(),"--xml",dir.resolve("after.xml").toString()));
        if(opts.length==0)args.add("--keep-detail");
        args.addAll(List.of(opts));
        return Main.run(args.toArray(String[]::new));
    }
    @Test public void cardAloneIsNotTheDetail()throws Exception{
        var r=inspect(list(card(item))+item,list(card(item)));
        assertEquals(1,r.issues.stream().filter(i->i.code.equals("DETAIL_GONE")).count());
        assertFalse(new Gson().toJson(r).contains("Private"));
    }
    @Test public void keepsDetailAcrossReflowAndReordering()throws Exception{
        for(String after:new String[]{item,item+list(card(item)),list(card(text("Other")))+item}){
            var r=inspect(list(card(item))+item,after);
            assertTrue(r.unknown.isEmpty());assertEquals("clear",r.status);
            assertFalse(new Gson().toJson(r).contains("Private"));
        }
    }
    @Test public void verifiesAJumpToAnotherKnownItemEvenAfterScrolling()throws Exception{
        String other=text("Private Second")+text("Private Sender");
        var r=inspect(card(item)+card(other)+item,card(other)+other);
        assertTrue(r.issues.stream().anyMatch(i->i.code.equals("DETAIL_SWITCHED")));
        assertFalse(new Gson().toJson(r).contains("Private"));
        assertEquals("incomplete",inspect(card(item)+item,card(other)+other).status);
    }
    @Test public void insufficientEvidenceNeverPasses()throws Exception{
        String other=text("Other")+text("Second Author");
        for(String before:new String[]{item,card(item),item+card(item)+card(item),item+card(item)+other+card(other),
                text("A")+card(text("A")),item+wrap("View","password=\"true\"",card(item)),
                card(item)+wrap("View","visible-to-user=\"false\"",item),card(item)+field("Private Subject","Private Author")}){
            assertEquals("incomplete",inspect(before,item).status);
        }
        for(String after:new String[]{text("Other"),item+item,text("Private Subject")+card(item)})
            assertEquals("incomplete",inspect(card(item)+item,after).status);
    }
    @Test public void pointSelectsVisibleNonActionTitleOnly()throws Exception{
        String title=text("Private Subject");
        assertEquals("clear",inspect(title,card(item)+item,"--detail-at","20,40").status);
        for(String src:new String[]{card(title),item,wrap("View","password=\"true\"",title)})
            assertEquals("incomplete",inspect(src,item,"--detail-at","20,40").status);
        assertEquals("incomplete",inspect(title,item,"--detail-at","300,40").status);
    }
    @Test(expected=IllegalArgumentException.class) public void rejectsCombinedMode()throws Exception{
        inspect(item,item,"--keep-detail","--detail-at","1,1");
    }
}
