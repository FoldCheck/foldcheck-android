package com.foldcheck.cli;

import com.google.gson.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class BatchTest {
    @Rule public TemporaryFolder dir=new TemporaryFolder();
    private Path file;
    private static final Gson GSON=new Gson();
    private static final String[] FLAGS={"--package","com.shop","--xml","ui one.xml","--density","2"};
    @Before public void init() throws Exception {
        file=dir.newFolder("cases").toPath().resolve("frames.jsonl");
        Files.writeString(file.resolveSibling("ui one.xml"),ScanTest.xml(ScanTest.FIELD.replace("440,98","440,198")));
    }
    private String row(String... extras) {
        List<String> a=new ArrayList<>(Arrays.asList(FLAGS));
        a.addAll(Arrays.asList(extras));
        return GSON.toJson(a);
    }
    private List<JsonObject> run(int expected,int jobs,String... rows) throws Exception {
        Files.write(file,List.of(rows));
        var bytes=new ByteArrayOutputStream();
        int status=Batch.run(file,jobs,new PrintStream(bytes));
        assertEquals(expected,status);
        var result=bytes.toString(java.nio.charset.StandardCharsets.UTF_8).lines()
            .map(x->JsonParser.parseString(x).getAsJsonObject()).toList();
        assertEquals(rows.length,result.size());
        for(int i=0;i<rows.length;i++) assertEquals(i+1,result.get(i).get("line").getAsInt());
        assertFalse(bytes.toString().contains("secret"));
        return result;
    }
    @Test public void reportsMatchSerialAndStayInOrder() throws Exception {
        String[] lines=new String[32];
        for(int i=0;i<lines.length;i++) lines[i]=i%2==0?row("--flat"):row("--fold","v:320:320");
        var results=run(1,4,lines);
        for(int i=0;i<lines.length;i++) {
            String[] args=GSON.fromJson(lines[i],String[].class);
            args[3]=file.resolveSibling(args[3]).toString();
            assertEquals(GSON.toJsonTree(Main.run(args)),results.get(i).get("report"));
        }
        run(0,1,row("--flat"));
    }
    @Test public void malformedCapturesNeverHideLaterResults() throws Exception {
        var result=run(2,3,"[]","not json",row("--flat"),row("--fold","v:320:320"),row(),"[1]","");
        assertEquals("clear",result.get(2).getAsJsonObject("report").get("status").getAsString());
        assertEquals("issues",result.get(3).getAsJsonObject("report").get("status").getAsString());
        assertEquals("incomplete",result.get(4).getAsJsonObject("report").get("status").getAsString());
        assertTrue(result.get(5).has("error"));
    }
    @Test public void rejectsNonlocalAndLiveInputs() throws Exception {
        Path outside=dir.newFile("outside.xml").toPath();
        Files.writeString(outside,ScanTest.xml(ScanTest.FIELD.replace("440,98","440,198")));
        Files.createSymbolicLink(file.resolveSibling("link.xml"),outside);
        var results=run(2,2,row("--serial","emulator-5582"),row("--after","5"),row("--visual"),
            row("--before","../outside.xml","--track","id"),row().replace("ui one.xml","link.xml"),
            row().replace("ui one.xml",outside.toString()),row("--xml","ui one.xml"),row("--batch","x"));
        for(var result:results) assertTrue(result.has("error"));
    }
    @Test public void checksWorkerCountAndEmptyBatch() throws Exception {
        Files.writeString(file,"");
        for(int n:new int[]{-1,0,1,5}) assertThrows(IllegalArgumentException.class,
            ()->Batch.run(file,n,System.out));
    }

    @Test public void actionMatchingCanShareAStateBaselineButNeedsAPair() throws Exception {
        var result=run(2,2,row("--flat","--compare-actions"),
                row("--flat","--before","ui one.xml","--compare-actions","--track","com.shop:id/address"));
        assertTrue(result.get(0).has("error"));
        var second=result.get(1).getAsJsonObject("report");
        assertEquals(1,second.get("actionsCompared").getAsInt());
        assertEquals("clear",second.get("status").getAsString());
    }
}
