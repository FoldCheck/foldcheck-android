package com.foldcheck.cli;

import com.google.gson.Gson;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** Offline only. One JSON argument array per line; leave the original captures untouched. */
final class Batch {
    private static final Gson JSON=new Gson();
    private static final Set<String> FILES=Set.of("--gesture-frame","--gesture-after","--edge-after","--restore-start","--list-start","--xml","--before","--png","--reveal","--ime");
    private static final Set<String> REPEAT=Set.of("--fold","--track","--require","--drag-at");
    private static final Set<String> SINGLE=Set.of("--check-nav-bar","--keep-detail","--detail-at","--check-fields","--keep-state","--keep-focus","--focus","--flat","--ink","--compare-actions","--safe","--package","--density");
    private static final int MAX_SIZE=8*1024*1024;
    private record Row(int line,Scan.Report report,String error) {
        int exit() { return report==null?2:switch(report.status) {
            case "clear" -> 0;
            case "issues" -> 1;
            default -> 2;
        }; }
    }

    private static String[] parse(Path root,String text) throws IOException {
        if(text.length()>65536) throw new IllegalArgumentException();
        List<String> args=new ArrayList<>();
        Set<String> seen=new HashSet<>();
        try(var input=new JsonReader(new StringReader(text))) {
            input.setStrictness(Strictness.STRICT);
            input.beginArray();
            while(input.hasNext()) {
                if(args.size()>=255 || input.peek()!=JsonToken.STRING) throw new IllegalArgumentException();
                String opt=input.nextString();
                if(!REPEAT.contains(opt) &&
                        (!(FILES.contains(opt)||SINGLE.contains(opt)) || !seen.add(opt)))
                    throw new IllegalArgumentException();
                args.add(opt);
                if("--check-nav-bar".equals(opt)||"--keep-detail".equals(opt)||"--check-fields".equals(opt)||"--keep-state".equals(opt)||"--keep-focus".equals(opt)||"--flat".equals(opt)||"--ink".equals(opt)||"--compare-actions".equals(opt)) continue;
                if(input.peek()!=JsonToken.STRING) throw new IllegalArgumentException();
                String value=input.nextString();
                if(FILES.contains(opt)) {
                    Path relative=Path.of(value);
                    if(relative.isAbsolute()) throw new IllegalArgumentException();
                    Path path=root.resolve(relative).normalize();
                    if(!path.startsWith(root)) throw new IllegalArgumentException();
                    path=path.toRealPath();
                    if(!path.startsWith(root) || !Files.isRegularFile(path)) throw new IllegalArgumentException();
                    value=path.toString();
                }
                args.add(value);
            }
            input.endArray();
            if(input.peek()!=JsonToken.END_DOCUMENT || !seen.contains("--xml"))
                throw new IllegalArgumentException();
        }
        return args.toArray(String[]::new);
    }

    private static Row inspect(Path root,int index,String source) {
        try {
            return new Row(index,Main.run(parse(root,source)),null);
        } catch(NoSuchFileException e) {
            return new Row(index,null,"未找到界面记录");
        } catch(IllegalArgumentException|IllegalStateException|com.google.gson.stream.MalformedJsonException e) {
            return new Row(index,null,"请检查批量参数、相对文件路径和输入格式");
        } catch(Exception e) {
            return new Row(index,null,"无法读取该组记录，请核对 XML 和图片");
        }
    }

    private static int write(Future<Row> task,PrintStream output) throws Exception {
        Row row=task.get();
        output.println(JSON.toJson(row));
        if(output.checkError()) throw new IOException("Cannot write batch output");
        return row.exit();
    }

    static int run(Path manifest,int jobs,PrintStream output) throws Exception {
        if(jobs<1 || jobs>4) throw new IllegalArgumentException("并行数应为 1 到 4");
        if(!Files.isRegularFile(manifest) || Files.size(manifest)>MAX_SIZE)
            throw new IllegalArgumentException("批量清单应为本地文件，至多 8 MiB");
        Path root=manifest.toRealPath().getParent();
        ExecutorService pool=Executors.newFixedThreadPool(jobs);
        Deque<Future<Row>> pending=new ArrayDeque<>();
        int exit=0,count=0;
        try(var reader=Files.newBufferedReader(manifest)) {
            for(String line;(line=reader.readLine())!=null;) {
                final int index=++count;
                if(index>10000) throw new IllegalArgumentException("单个清单最多一万条记录");
                final String source=line;
                pending.add(pool.submit(()->inspect(root,index,source)));
                if(pending.size()>=jobs) exit=Math.max(exit,write(pending.removeFirst(),output));
            }
            if(count==0) throw new IllegalArgumentException("清单为空");
            while(!pending.isEmpty()) exit=Math.max(exit,write(pending.removeFirst(),output));
            return exit;
        } finally { pool.shutdownNow(); }
    }
}
