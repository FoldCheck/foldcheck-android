package com.foldcheck.cli;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import javax.imageio.ImageIO;
import com.google.gson.*;
import static org.junit.Assert.*;

public class FoldInkTest {
    @Rule public TemporaryFolder work=new TemporaryFolder();
    private JsonObject scan(int start,int end,boolean horizontal,boolean decor,boolean tap)throws Exception{
        Path xml=work.getRoot().toPath().resolve("frame.xml");
        Path png=xml.resolveSibling("frame.png");
        String data="<hierarchy rotation='0'><node package='com.shop' bounds='[0,0][250,250]'>"+
                "<node package='com.shop' text='test private contents' class='android.widget.TextView'"+
                " clickable='"+tap+"' bounds='[10,10][240,240]'/></node></hierarchy>";
        Files.writeString(xml,data);
        BufferedImage img=new BufferedImage(250,250,BufferedImage.TYPE_INT_RGB);
        for(int y=0;y<250;y++)for(int x=0;x<250;x++){
            int u=horizontal?y:x,v=horizontal?x:y;
            boolean ink=u>=start && u<end && v>=70 && v<100;
            img.setRGB(x,y,(ink || decor && x<125)?0x151515:0xeeeeee);
        }
        ImageIO.write(img,"png",png.toFile());
        var report=Main.run(new String[]{"--package","com.shop","--density","2","--xml",xml.toString(),
                "--png",png.toString(),"--ink","--fold",(horizontal?"h:":"v:")+"120:130"});
        String raw=new Gson().toJson(report);
        assertFalse(raw.contains("test private contents"));
        assertEquals(1,report.issues.size());
        return JsonParser.parseString(raw).getAsJsonObject();
    }
    @Test public void separatesTextBoundsFromTouchAreas() throws Exception {
        for(boolean axis:new boolean[]{false,true}){
            var side=scan(30,82,axis,false,false);
            assertEquals("ONE_SIDE",side.getAsJsonObject("ink").getAsJsonObject("1").get("position").getAsString());
            var both=scan(96,145,axis,false,false);
            assertEquals("BAND",both.getAsJsonObject("ink").getAsJsonObject("1").get("position").getAsString());
            assertFalse(scan(30,82,axis,false,true).has("ink"));
        }
    }
    @Test public void cannotConcludeFromEmptyOrComplexBackground() throws Exception {
        for(boolean noise:new boolean[]{true,false}){
            var result=scan(0,0,false,noise,false);
            assertEquals("UNKNOWN",result.getAsJsonObject("ink").getAsJsonObject("1").get("position").getAsString());
            assertEquals("incomplete",result.get("status").getAsString());
        }
    }
}
