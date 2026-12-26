package com.foldcheck.cli;
import java.nio.file.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class NavigationBarTest {
    @Rule public TemporaryFolder tmp=new TemporaryFolder();
    private static String bar(String bounds) {
        return "<node package='com.shop' resource-id='android:id/navigationBarBackground' class='android.view.View' bounds='"+bounds+"'/>";
    }
    private static String button(String bounds) {
        return "<node package='com.shop' clickable='true' class='android.widget.Button' bounds='"+bounds+"'/>";
    }
    private Scan.Report scan(String body)throws Exception{
        Path xml=tmp.getRoot().toPath().resolve("test.xml");
        Files.writeString(xml, ScanTest.xml(body));
        return Main.run(new String[]{"--xml",xml.toString(),"--package","com.shop","--density","2","--flat","--check-nav-bar"});
    }
    @Test public void warnsOnButtonUnderBottomOrSideBar()throws Exception{
        String action=button("[310,980][635,1160]");
        for(String rect:new String[]{"[0,1100][640,1200]","[540,0][640,1200]"}){
            var report=scan(action+bar(rect));
            assertEquals(1,report.issues.stream().filter(i->i.code.equals("NAV_BAR")).count());
            assertEquals("issues",report.status);
        }
    }
    @Test public void ignoresTouchingEdge()throws Exception{
        String body=button("[20,960][620,1100]")+bar("[0,1100][640,1200]");
        assertEquals("clear",scan(body).status);
    }
    @Test public void noBarOrBogusBarIsNotProof()throws Exception{
        String action=button("[0,500][180,650]"),bottom=bar("[0,1100][640,1200]");
        for(String b:new String[]{"",bottom+bottom,bar("[0,500][640,600]"),bar("[0,0][640,1200]"),
                bottom.replace("android:id","fake:id"),bottom.replace("com.shop","org.other")}){
            assertEquals("incomplete",scan(action+b).status);
        }
    }
}
