package com.foldcheck.cli;
import java.nio.file.*;
import java.util.*;
import com.google.gson.Gson;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class ListPositionTest {
    @Rule public TemporaryFolder tmp=new TemporaryFolder();
    private static String column(boolean compose,String... labels){
        StringBuilder s=new StringBuilder();
        int top=20;
        for(String name:labels){
            String bounds=" package='com.shop' bounds='[0,"+top+"][600,"+(top+120)+"]'";
            s.append("<node class='android.view.View' clickable='true'"+bounds+">"+
                    "<node class='android.widget.TextView' text='"+name+"'"+bounds+"/></node>");
            top+=135;
        }
        String body="<node class='"+(compose?"android.view.View":"androidx.recyclerview.widget.RecyclerView")+
                "' scrollable='true' package='com.shop' bounds='[0,0][600,950]'>"+s+"</node>";
        return !compose?body:"<node class='androidx.compose.ui.platform.ComposeView' package='com.shop' bounds='[0,0][640,1200]'>"+body+"</node>";
    }
    private Scan.Report compare(String top,String from,String to)throws Exception{
        var d=tmp.getRoot().toPath();
        var args=new ArrayList<>(List.of("--package","com.shop","--flat","--density","2"));
        for(var entry:Map.of("--xml",to,"--before",from,"--list-start",top).entrySet()){
            Path file=d.resolve(entry.getKey()+".xml");
            args.add(entry.getKey());
            args.add(Files.writeString(file,ScanTest.xml(entry.getValue())).toString());
        }
        return Main.run(args.toArray(String[]::new));
    }
    private static final String TOP=column(true,"Private First","Second","Third");
    private static final String LATER=column(true,"Fourth","Fifth","Sixth");
    @Test public void distinguishesResetFromResize()throws Exception{
        var r=compare(TOP,LATER,TOP);
        assertEquals("issues",r.status);
        assertEquals(1,r.issues.stream().filter(i->i.code.equals("LIST_RESET")).count());
        assertFalse(new Gson().toJson(r).contains("Private"));
        for(String t:new String[]{LATER,column(true,"Third","Fourth"),column(true,"Private First","Second","Third","Fourth","Fifth","Sixth")}){
            assertEquals("clear",compare(TOP,LATER,t).status);
        }
        assertEquals("clear",compare(TOP,TOP,TOP).status);
    }
    @Test public void recordsACommonEndWithoutClaimingTheFirstRowStayed()throws Exception{
        var r=compare(TOP,LATER,column(true,"Fifth","Sixth"));
        assertTrue(new Gson().toJson(r).contains("END_VISIBLE"));
        assertEquals("incomplete",compare(TOP,LATER,column(true,"Other","Sixth")).status);
    }
    @Test public void comparesNativeRecyclerRows()throws Exception{
        var top=column(false,"A","B");
        var r=compare(top,column(false,"C","D"),top);
        assertTrue(r.issues.stream().anyMatch(i->i.code.equals("LIST_RESET")));
    }
    @Test public void rejectsAmbiguityAndDifferentCategories()throws Exception{
        for(String t:new String[]{column(true,"Private First","Two"),column(true,"Seventh","Eighth"),
              column(true,"Fourth","Fourth"),TOP+LATER,TOP.replace("text='Private","password='true' text='Private"),
              TOP.replace("text='Private First'","visible-to-user='false' text='Private First'")}){
            var r=compare(TOP,LATER,t);
            assertEquals("incomplete",r.status);
            assertFalse(r.issues.stream().anyMatch(i->i.code.equals("LIST_RESET")));
        }
        assertEquals("incomplete",compare(column(true,"Same","Same"),LATER,TOP).status);
        assertEquals("incomplete",compare(TOP,column(true,"Same","Same"),TOP).status);
    }
    @Test public void partialReferenceCannotClaimSuccess()throws Exception{
        var r=compare(column(true,"Only"),LATER,LATER);
        assertEquals("incomplete",r.status);
    }
}
