package com.foldcheck.cli;

import com.google.gson.Gson;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
import java.nio.file.*;

public class ContinuityTest {
    @Rule public TemporaryFolder tmp=new TemporaryFolder();
    static String wrap(String cls,String attrs,String children) {
        return "<node package=\"org.app\" class=\"android.widget."+cls+"\" bounds=\"[0,0][300,100]\" "+attrs+">"+children+"</node>";
    }
    static String text(String s){return wrap("TextView","text=\""+s+"\"","");}
    static String field(String title,String value){return wrap("EditText","text=\""+value+"\"",text(title));}
    static String row(String label,boolean checked){
        return wrap("View","",text(label)+wrap("CheckBox","checkable=\"true\" checked=\""+checked+"\" clickable=\"true\" resource-id=\"box\"",""));
    }
    static String list(String rows){return wrap("View","scrollable=\"true\"",rows);}
    static String xml(String body){return "<hierarchy>"+wrap("View","",body)+"</hierarchy>";}
    Scan.Report inspect(String a,String b)throws Exception{
        Path dir=tmp.getRoot().toPath();
        Files.writeString(dir.resolve("before.xml"),xml(a));
        Files.writeString(dir.resolve("after.xml"),xml(b));
        return Main.run(new String[]{"--package","org.app","--flat","--density","1","--keep-state",
                    "--before",dir.resolve("before.xml").toString(),"--xml",dir.resolve("after.xml").toString()});
    }
    @Test public void reorderedRowsUseIdentityAndIgnoreInvisibleTail()throws Exception{
        String a=row("private label",true),b=row("b",false);
        var result=inspect(list(a+b+row("c",true)),list(b+a));
        assertTrue(result.unknown.toString(),result.unknown.isEmpty());
        assertFalse(result.issues.stream().anyMatch(i->i.code.equals("STATE_CHANGED")));
        assertTrue(new Gson().toJson(result).contains("\"rowsCompared\":2"));
        result=inspect(list(a+b),list(b+row("private label",false)));
        assertEquals(1,result.issues.stream().filter(i->i.code.equals("STATE_CHANGED")).count());
        assertFalse(new Gson().toJson(result).contains("private label"));
    }
    @Test public void labelOrToggleAndNoPrivateText()throws Exception{
        String a=wrap("View","checkable=\"true\" checked=\"true\"",text("hide"));
        var result=inspect(a+field("name","private input"),field("name","new value")+a.replace("checked=\"true","checked=\"false"));
        assertEquals(2,result.issues.stream().filter(i->i.code.equals("STATE_CHANGED")).count());
        assertFalse(new Gson().toJson(result).contains("private input"));
    }
    @Test public void lostEditorIsOneRiskNotThreeLostValues()throws Exception{
        String a=field("one","v")+field("two","w")+field("three","x");
        var r=inspect(a,field("filter","All"));
        assertEquals(1,r.issues.stream().filter(i->i.code.equals("FIELDS_GONE") && i.node.bounds==null).count());
        assertTrue(r.issues.stream().noneMatch(i->i.code.equals("STATE_CHANGED")));
    }
    @Test public void absentTextAttributeIsNotEvidenceOfEmptyInput()throws Exception{
        var result=inspect(field("one","value"),wrap("EditText","",text("one")));
        assertFalse(result.unknown.isEmpty());
        assertTrue(result.issues.stream().noneMatch(i->i.code.equals("STATE_CHANGED")));
    }
    @Test public void explicitTrackingAndAutomaticDetectionCountOnce()throws Exception{
        String field=wrap("EditText","resource-id=\"id\" text=\"$value\"","");
        Path dir=tmp.getRoot().toPath();
        Files.writeString(dir.resolve("a.xml"),xml(field.replace("$value","old")));
        Files.writeString(dir.resolve("b.xml"),xml(field.replace("$value","new")));
        var result=Main.run(new String[]{"--package","org.app","--flat","--density","1","--keep-state","--track","id",
            "--before",dir.resolve("a.xml").toString(),"--xml",dir.resolve("b.xml").toString()});
        assertEquals(1,result.issues.stream().filter(i->i.code.equals("STATE_CHANGED")).count());
    }

    @Test public void unknownForAmbiguousLabelsAndUnrelatedRows()throws Exception {
        String r=row("duplicate",true);
        for(String a:new String[]{list(r+r),list(row("other",false)),field("one","a")+field("one","b"),
            wrap("EditText","password=\"true\" resource-id=\"private_id\" text=\"private value\"",""),
            wrap("CheckBox","checkable=\"true\"",text("hide"))}){
            var result=inspect(a,list(r));
            assertFalse(result.unknown.isEmpty());
            assertTrue(result.issues.stream().noneMatch(i->i.code.equals("STATE_CHANGED")||i.code.equals("FIELDS_GONE")));
            assertFalse(new Gson().toJson(result).contains("private value"));
        }
    }

    static String scrollForm(String children){return wrap("ScrollView","scrollable=\"false\"",children);}
    @Test public void directLabelledInputsAreNotRowsInAForm()throws Exception {
        String a=field("name","tea"), b=field("amount","2");
        var r=inspect(scrollForm(a+b),scrollForm(b+a));
        assertTrue(r.unknown.toString(),r.unknown.isEmpty());
        assertEquals(2,r.continuity.compared);
        assertEquals(0,r.continuity.changed);
        var changed=inspect(a+b,scrollForm(field("name","coffee")+b));
        assertEquals(1,changed.continuity.changed);
    }
    @Test public void scrollFormWithMissingOrDuplicateLabelsIsUncertain()throws Exception {
        String a=field("name","tea"), b=field("amount","2");
        var r=inspect(scrollForm(a+b),scrollForm(a));
        assertFalse(r.unknown.isEmpty());
        assertEquals(0,r.continuity.disappeared);
        assertFalse(inspect(scrollForm(a+a),scrollForm(a)).unknown.isEmpty());
        assertFalse(inspect(list(a+b),list(a+b)).unknown.isEmpty());
    }

    @Test public void scrollFormCanIncludeLabelledFilterSwitches()throws Exception{
        String toggle=wrap("View","checkable=\"true\" checked=\"true\"",text("hide"));
        String form=field("name","tea")+toggle;
        var r=inspect(scrollForm(form),form.replace("checked=\"true","checked=\"false"));
        assertEquals(2,r.continuity.compared);
        assertEquals(1,r.continuity.changed);
        assertTrue(r.unknown.isEmpty());
        assertFalse(inspect(scrollForm(toggle+toggle),scrollForm(toggle)).unknown.isEmpty());
    }
}
