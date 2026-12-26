package com.foldcheck.cli;

import java.awt.image.BufferedImage;
import java.util.*;
import com.foldcheck.core.Geometry.Box;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;
import org.junit.Test;
import static org.junit.Assert.*;

public class VisualTest {
    private static final Box BOX=new Box(0,0,120,150);
    private static BufferedImage fixture(int... bands) {
        BufferedImage img=new BufferedImage(120,150,BufferedImage.TYPE_INT_RGB);
        for(int i=0;i<bands.length;i+=2)
            for(int y=bands[i];y<bands[i+1];y++)
                for(int x=28;x<94;x++) if (x%12<5) img.setRGB(x,y,0xffffff);
        return img;
    }
    @Test public void separatesRealRowsFromDotsAndBlankPixels() {
        assertEquals(2,Visual.rows(fixture(29,58,78,106),BOX,2));
        assertEquals(1,Visual.rows(fixture(32,38,45,78),BOX,2));
        assertEquals(1,Visual.rows(fixture(27,70),BOX,2));
        assertEquals(0,Visual.rows(fixture(),BOX,2));
    }
    @Test public void neverGuessesAboutAnInvisibleOrMismatchedCapture() throws Exception {
        String field="<node class='android.widget.Button' text='UPDATE' clickable='true' package='com.shop' bounds='[0,0][120,150]'/>";
        Scan s=Scan.read("<hierarchy rotation='0'>"+field+"</hierarchy>","com.shop");
        Scan.Report r=s.report(2,null,List.of(),List.of(),null,List.of());
        Visual.inspect(s,r,encode(fixture()));
        assertEquals("incomplete",r.status);
        assertEquals(1,r.visualUnknown);
        assertThrows(Exception.class,()->Visual.inspect(s,r,new byte[0]));
        assertThrows(Exception.class,()->Visual.inspect(s,r,encode(new BufferedImage(32,32,1))));
    }
    @Test public void buttonOnlyNoRawCaptions() throws Exception {
        String field="<node class='android.widget.Button' text='UPDATE' clickable='true' package='com.shop' bounds='[0,0][120,150]'/>";
        for(String type:List.of("Button","EditText")) {
            Scan s=Scan.read("<hierarchy rotation='0'>"+field.replace("Button",type)+"</hierarchy>","com.shop");
            Scan.Report r=s.report(2,null,List.of(),List.of(),null,List.of());
            Visual.inspect(s,r,encode(fixture(29,58,78,106)));
            assertEquals(type.equals("Button")?1:0,r.issues.size());
            assertFalse(new com.google.gson.Gson().toJson(r).contains("UPDATE"));
        }
    }
    static byte[] encode(BufferedImage img) throws Exception {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        ImageIO.write(img,"png",bytes);
        return bytes.toByteArray();
    }
}
