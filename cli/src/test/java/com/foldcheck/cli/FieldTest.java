package com.foldcheck.cli;

import com.google.gson.Gson;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
import java.nio.file.*;

public class FieldTest {
    @Rule public TemporaryFolder tmp=new TemporaryFolder();
    String field(int y,int height,int label,boolean combo){
        return "<node package='org.test' class='android.widget.EditText' text='private input' bounds='[10,"+y+"][540,"+(y+height)+"]'>"+
            (label==0?"":"<node package='org.test' class='android.widget.TextView' text='sensitive caption' bounds='[30,"+y+"][160,"+(y+label)+"]'/>")+
            (combo?"<node package='org.test' class='android.widget.Spinner' bounds='[465,"+y+"][530,"+(y+55)+"]'/>":"")+"</node>";
    }
    String peers(){return field(10,171,64,false)+field(200,130,56,false);}
    Scan.Report scan(String body)throws Exception{
        Path p=tmp.newFile().toPath();
        Files.writeString(p,"<hierarchy><node class='View' package='org.test' bounds='[0,0][600,1400]'>"+body+"</node></hierarchy>");
        return Main.run(new String[]{"--package","org.test","--density","2","--flat","--check-fields","--xml",p.toString()});
    }
    @Test public void thinLabelFoundEvenWhenTapMeetsMinimum()throws Exception{
        var r=scan(peers()+field(400,96,7,true));
        assertEquals("issues",r.status);
        assertEquals(1,r.issues.size());
        assertEquals("FIELD_CAPTION_CLIPPED",r.issues.get(0).code);
        assertEquals(7,r.issues.get(0).node.bounds.height());
        var data=new Gson().toJson(r);
        assertFalse(data.contains("sensitive caption"));
        assertFalse(data.contains("private input"));
    }
    @Test public void compressedAnonymousPickerWithTwoLabelledPeers()throws Exception{
        var r=scan(peers()+field(400,96,0,true));
        assertEquals("FIELD_COMPRESSED",r.issues.get(0).code);
        assertEquals(1,r.issues.size());
        assertTrue(scan(peers()+field(400,150,0,true)).issues.isEmpty());
        assertTrue(scan(peers()+field(400,96,0,false)).issues.isEmpty());
        assertTrue(scan(field(10,171,64,false)+field(400,96,0,true)).issues.isEmpty());
    }
    @Test public void noMatchingBetweenDifferentContainersOrWidths()throws Exception{
        var f=field(400,96,0,true);
        assertTrue(scan(peers()+f.replace("540","580")).issues.isEmpty());
        assertTrue(scan(peers()+"<node package='org.test' class='View' bounds='[0,390][600,550]'>"+f+"</node>").issues.isEmpty());
    }
    @Test public void normalFieldsAndNoEvidence()throws Exception {
        assertEquals("clear",scan(peers()+field(400,130,32,true)).status);
        assertEquals("incomplete",scan(field(10,130,9,true).replace("class='android.widget.EditText'","class='android.widget.EditText' password='true'")).status);
    }
}
