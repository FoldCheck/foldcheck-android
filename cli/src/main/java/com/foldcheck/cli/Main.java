package com.foldcheck.cli;

import com.foldcheck.core.Geometry.*;
import com.google.gson.GsonBuilder;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;

/** Read-only CLI. No shell interpolation, installation, gesture, network or device mutation. */
public final class Main {
    private static final int LIMIT=16*1024*1024;
    private static final String HELP="""
            foldcheck-app --package com.example (--serial emulator-5554 | --xml view.xml --density 2)
              [--fold v:840:840 | --fold h:550:580 | --flat] [--safe left,top,right,bottom]
              [--check-fields] [--check-nav-bar] [--keyboard (live) | --ime input.ime (replay)] [--focus com.example:id/amount | --keep-focus]
              [--visual (live) | --png screen.png (replay)] [--ink] [--reveal scrolled.xml | --edge-after scrolled.xml (replay) | --edge-wait seconds (live)]
              [--require com.example:id/save] [(--before previous.xml | --after 5) (--track com.example:id/note | --compare-actions | --keep-focus | --keep-state | --keep-detail | --detail-at x,y | --list-start first.xml)]
            foldcheck-app --batch frames.jsonl [--jobs 1..4]
            --gestures checks back-swipe and navigation insets on a live full-screen device. Includes the navigation check.
            --drag-at x,y declares an unlabeled large custom leaf as a horizontal scroller. The interior remains unknown.
            --gesture-frame view.bars replays the matching display sample. Pair --edge-after with --gesture-after next.bars.
            --edge-after compares edge controls after a scroll, checks the navigation bar and keeps all initial alerts.
            --edge-wait 5 takes a second read-only capture after a manual scroll. Keep the window unchanged.
            --restore-start initial.xml with --detail-at x,y checks for a return to the untouched destination screen.
            --check-nav-bar checks interactive bounds against the system navigation background when exposed.
            --check-fields measures field captions and dropdowns.
            --list-start first.xml checks for a return to the start of an unchanged vertical list. Capture its first page before scrolling.
            --keep-detail matches the open item in a two-pane screen. --detail-at x,y selects a standalone title in the first capture.
            --keep-state compares labelled fields and checkboxes on the same screen. Do not edit between captures.
            Each line is a JSON string array of offline flags. Paths are relative to the manifest.
            Pixels in screen coordinates. Repeat --fold, --require or --track as needed.
            Exit 0 clear for observed checks, 1 issues, 2 incomplete or invalid capture.
            """;
    private static final Pattern FEATURE=Pattern.compile("(fold|hinge)-\\[(\\d+),(\\d+),(\\d+),(\\d+)\\]");
    private static final String META="wm size; wm density; getprop ro.kernel.qemu; settings get global display_features; "
            +"cmd device_state print-state; cmd overlay lookup android android:array/config_device_state_postures; wm folded-area";
    private static String adb(String serial,String command) throws Exception {
        return new String(adbBytes(serial,command),StandardCharsets.UTF_8).trim();
    }
    private static byte[] adbBytes(String serial,String command) throws Exception {
        Process p=new ProcessBuilder("adb","-s",serial,"exec-out","sh","-c",command)
                .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        try {
            CompletableFuture<byte[]> stream=CompletableFuture.supplyAsync(()->{
                try { return p.getInputStream().readNBytes(LIMIT+1); }
                catch (IOException ex) { throw new UncheckedIOException(ex); }
            });
            byte[] bytes=stream.get(20,TimeUnit.SECONDS);
            if (bytes.length>LIMIT || !p.waitFor(2,TimeUnit.SECONDS) || p.exitValue()!=0)
                throw new IOException("ADB failed");
            return bytes;
        } finally { p.destroyForcibly(); }
    }
    private static String load(String file) throws IOException {
        return new String(loadBytes(file),StandardCharsets.UTF_8);
    }
    private static byte[] loadBytes(String file) throws IOException {
        try (InputStream in=Files.newInputStream(Path.of(file))) {
            byte[] bytes=in.readNBytes(LIMIT+1);
            if (bytes.length>LIMIT) throw new IllegalArgumentException("文件超过 16 MiB");
            return bytes;
        }
    }
    private static String tree(String raw) {
        int end=raw.lastIndexOf("</hierarchy>");
        if (end<0) throw new IllegalArgumentException("无法读取应用界面，确认连接、解锁和当前窗口");
        return raw.substring(0,end+12);
    }

    // Only accept the emulator's full-span feature and a framework-mapped posture.
    static List<Fold> emulatorFolds(String raw,String posture,int rotation,int w,int h) {
        if (rotation<0 || rotation>3 || !List.of("1","2","3").contains(posture)) return null;
        List<Fold> folds=new ArrayList<>();
        for (String feature:raw.split(";")) {
            Matcher m=FEATURE.matcher(feature);
            if (!m.matches()) return null;
            int l=Integer.parseInt(m.group(2)),t=Integer.parseInt(m.group(3));
            int r=Integer.parseInt(m.group(4)),b=Integer.parseInt(m.group(5));
            boolean v=t==0 && b==h;
            if ((!v && !(l==0 && r==w)) || r>w || b>h || r<l || b<t) return null;
            if (posture.equals("1") || (posture.equals("3") && m.group(1).equals("fold"))) continue;
            int start=v?l:t, end=v?r:b, span=v?w:h;
            if (rotation==2 || (v && rotation==1) || (!v && rotation==3)) {
                int old=start; start=span-end; end=span-old;
            }
            folds.add(new Fold(v^(rotation%2==1),start,end,true));
        }
        return folds;
    }
    static List<Fold> infer(String meta,int rotation,Box window) {
        Matcher m=Pattern.compile("(?m)^Physical size: (\\d+)x(\\d+)$").matcher(meta);
        if (!m.find() || !meta.contains("density: "))return null;
        int w=Integer.parseInt(m.group(1)),h=Integer.parseInt(m.group(2));
        String[] rows=meta.substring(meta.lastIndexOf("density: ")).split("\\R");
        if(rows.length<5 || !rows[1].equals("1") || !rows[3].matches("[0-9]+"))return null;
        String posture=null;
        for(int i=4;i<rows.length;i++){
            if(rows[i].matches("[0-9]+:[123]") && rows[i].startsWith(rows[3]+":")){
                if(posture!=null)return null;
                posture=rows[i].split(":")[1];
            }
        }
        if(posture==null)return null;
        if("1".equals(posture)){
            // A closed sensor alone does not imply the app was resized onto the cover.
            Matcher cover=Pattern.compile("(?m)^Folded area: (\\d+),(\\d+),(\\d+),(\\d+)$").matcher(meta);
            Matcher size=Pattern.compile("(?m)^Override size: (\\d+)x(\\d+)$").matcher(meta);
            if(!cover.find() || !size.find())return null;
            int l=Integer.parseInt(cover.group(1)),t=Integer.parseInt(cover.group(2));
            int r=Integer.parseInt(cover.group(3)),b=Integer.parseInt(cover.group(4));
            int cw=Integer.parseInt(size.group(1)),ch=Integer.parseInt(size.group(2));
            if(r>w || b>h || r-l!=cw || b-t!=ch || cw<1 || ch<1 || (cw==w && ch==h))return null;
            boolean swap=rotation%2==1;
            if(window==null || window.left!=0 || window.top!=0 || window.right!=(swap?ch:cw)
                    || window.bottom!=(swap?cw:ch))return null;
        }else if(meta.contains("Override size:"))return null;
        return emulatorFolds(rows[2],posture,rotation,w,h);
    }
    private static float density(String meta) {
        Matcher m=Pattern.compile("density: (\\d+)").matcher(meta);
        int value=0;
        while (m.find()) value=Integer.parseInt(m.group(1));
        if (value==0) throw new IllegalArgumentException("无法获取密度，需指定 --density");
        return value/160f;
    }

    static Scan.Report run(String[] args) throws Exception {
        String pkg=null,serial=null,xml=null,before=null,startList=null,restoreStart=null;
        float density=0;
        boolean flat=false,visual=false,actions=false,ink=false;
        String png=null,reveal=null,edgeAfter=null,focus=null,ime=null,keyboardRaw=null;
        ReadingEvidence.Point point=null;
        List<GestureEvidence.Point> dragPoints=new ArrayList<>();
        boolean detail=false,navBar=false,gestures=false;
        String frame=null,laterFrame=null,windowData=null;
        boolean keyboard=false,keepFocus=false,keepState=false,checkFields=false;
        KeyboardEvidence.State input=null;
        byte[] pixels=null;
        int delay=0,edgeWait=0;
        Box safe=null;
        List<Fold> folds=new ArrayList<>();
        List<String> required=new ArrayList<>(),tracked=new ArrayList<>();
        for (int i=0;i<args.length;i++) {
            String key=args[i];
            if(key.equals("--gestures")){
                if(gestures)throw new IllegalArgumentException("重复指定手势检查");
                gestures=true; continue;
            }
            if(key.equals("--check-nav-bar")){ navBar=true; continue; }
            if(key.equals("--keep-detail")){
                if(detail)throw new IllegalArgumentException("重复指定详情检查");
                detail=true; continue;
            }
            if(key.equals("--compare-actions")){ actions=true; continue; }
            if (key.equals("--check-fields")){ checkFields=true; continue; }
            if (key.equals("--keep-state")){ keepState=true; continue; }
            if (key.equals("--keep-focus")){ keepFocus=true; continue; }
            if (key.equals("--keyboard")){ keyboard=true; continue; }
            if (key.equals("--ink")) { ink=true; continue; }
            if (key.equals("--visual")) { visual=true; continue; }
            if (key.equals("--flat")) { flat=true; continue; }
            if (++i>=args.length) throw new IllegalArgumentException("缺少参数值");
            String value=args[i];
            switch (key) {
                case "--package" -> pkg=value;
                case "--serial" -> serial=value;
                case "--xml" -> xml=value;
                case "--ime" -> ime=value;
                case "--drag-at" -> {
                    if(dragPoints.size()>=32)throw new IllegalArgumentException("横滑位置过多");
                    dragPoints.add(GestureEvidence.Point.parse(value));
                }
                case "--gesture-frame" -> {
                    if(frame!=null)throw new IllegalArgumentException("重复指定系统手势记录");
                    frame=value;
                }
                case "--gesture-after" -> {
                    if(laterFrame!=null)throw new IllegalArgumentException("重复指定滚动后的系统手势记录");
                    laterFrame=value;
                }
                case "--focus" -> focus=value;
                case "--reveal" -> reveal=value;
                case "--edge-wait" -> {
                    if(edgeWait!=0 || !value.matches("[1-9][0-9]?") || (edgeWait=Integer.parseInt(value))>60)
                        throw new IllegalArgumentException("滚动等待时间应在 1 到 60 秒之间");
                    navBar=true;
                }
                case "--edge-after" -> {
                    if(edgeAfter!=null)throw new IllegalArgumentException("只需一份滚动后的界面");
                    edgeAfter=value;navBar=true;
                }
                case "--png" -> png=value;
                case "--density" -> {
                    density=Float.parseFloat(value);
                    if (!(density>0 && density<=20)) throw new IllegalArgumentException("屏幕密度无效");
                }
                case "--safe" -> {
                    String[] p=value.split(",",-1);
                    if (p.length!=4) throw new IllegalArgumentException("安全区需要四个坐标");
                    safe=new Box(Integer.parseInt(p[0]),Integer.parseInt(p[1]),Integer.parseInt(p[2]),Integer.parseInt(p[3]));
                }
                case "--fold" -> {
                    if (!value.matches("[vh]:[0-9]+:[0-9]+")) throw new IllegalArgumentException("折叠区格式如 v:840:840");
                    String[] p=value.split(":");
                    folds.add(new Fold(p[0].equals("v"),Integer.parseInt(p[1]),Integer.parseInt(p[2]),true));
                }
                case "--require" -> required.add(value);
                case "--detail-at" -> {
                    if(detail)throw new IllegalArgumentException("重复指定详情检查");
                    point=ReadingEvidence.Point.parse(value);
                    detail=true;
                }
                case "--restore-start" -> {
                    if(restoreStart!=null)throw new IllegalArgumentException("只需一份恢复参照");
                    restoreStart=value;
                }
                case "--list-start" -> {
                    if(startList!=null)throw new IllegalArgumentException("只需一份首屏参照");
                    startList=value;
                }
                case "--before" -> before=value;
                case "--after" -> {
                    delay=Integer.parseInt(value);
                    if (delay<1 || delay>300) throw new IllegalArgumentException("等待时间范围为 1 到 300 秒");
                }
                case "--track" -> tracked.add(value);
                default -> throw new IllegalArgumentException("未知参数，请查看 --help");
            }
        }
        if (pkg==null || pkg.isBlank() || (xml==null)==(serial==null) || (xml!=null && density==0)
                || (!dragPoints.isEmpty() && !gestures && frame==null)
                || (gestures && serial==null) || (frame!=null && xml==null)
                || ((frame!=null && edgeAfter!=null)!=(laterFrame!=null)) || (frame!=null && reveal!=null)
                || (keyboard && serial==null) || (ime!=null && xml==null)
                || (focus!=null && (focus.isBlank() || keepFocus))
                || (ink && serial==null && png==null)
                || (edgeWait!=0 && serial==null) || (edgeAfter!=null && (xml==null || reveal!=null))
                || (visual && serial==null) || ((png!=null || reveal!=null) && xml==null)
                || (flat && !folds.isEmpty()) || (before==null && delay==0)!=(tracked.isEmpty() && !actions && !keepFocus && !keepState && !detail && startList==null) || folds.size()>8
                || (delay!=0 && (before!=null || serial==null)))
            throw new IllegalArgumentException(HELP);
        Scan s;
        boolean position=startList!=null, restore=restoreStart!=null;
        if(restore && point==null)throw new IllegalArgumentException("--restore-start 需要 --detail-at 指定原内容位置");
        Scan.Extras prior=new Scan.Extras(detail,position,false,restore);
        boolean system=gestures || frame!=null;
        Scan.Extras current=new Scan.Extras(detail,position,navBar,restore,edgeAfter!=null || edgeWait>0,system);
        Scan top=position?Scan.read(tree(load(startList)),pkg,false,false,false,false,false,new Scan.Extras(false,true,false)):null;
        Scan prev=before==null?null:Scan.read(tree(load(before)),pkg,actions,false,false,keepState,false,prior);
        String first="",metadata="";
        String foldSource=flat || !folds.isEmpty()?"explicit":"unknown";
        if (xml!=null) {
            s=Scan.read(tree(load(xml)),pkg,actions,reveal!=null,ink,keepState,checkFields,current);
            if (png!=null) pixels=loadBytes(png);
            if(frame!=null)s.attachGestures(load(frame),dragPoints);
            if(ime!=null)input=KeyboardEvidence.parse(load(ime),pkg,s);
            if (foldSource.equals("unknown")) folds=null;
        } else {
            if (delay!=0) {
                first=adb(serial,META);
                prev=Scan.read(tree(adb(serial,"uiautomator dump /dev/tty")),pkg,actions,false,false,keepState,false,prior);
                if (!first.equals(adb(serial,META))) throw new IllegalArgumentException("首次采集时姿态不稳定");
                System.err.println("已记录初始界面，请在 "+delay+" 秒内折叠、展开或改变窗口大小");
                Thread.sleep(delay*1000L);
            }
            metadata=adb(serial,META);
            if(gestures)windowData=adb(serial,GestureEvidence.CAPTURE);
            if(keyboard)keyboardRaw=adb(serial,KeyboardEvidence.CAPTURE);
            s=Scan.read(tree(adb(serial,"uiautomator dump /dev/tty")),pkg,actions,false,ink,keepState,checkFields,current);
            if (ink || (visual && !s.labels.isEmpty())) pixels=adbBytes(serial,"screencap -p");
            if (!metadata.equals(adb(serial,META))) throw new IllegalArgumentException("采集中姿态发生变化，请在窗口稳定后重试");
            if(keyboard && keyboardRaw.equals(adb(serial,KeyboardEvidence.CAPTURE)))
                input=KeyboardEvidence.parse(keyboardRaw,pkg,s);
            if(gestures && windowData.equals(adb(serial,GestureEvidence.CAPTURE)))s.attachGestures(windowData,dragPoints);
            if (density==0) density=density(metadata);
            if (foldSource.equals("unknown")) {
                folds=infer(metadata,s.rotation,input==null?s.window:input.display());
                if (folds!=null) foldSource=metadata.contains("Override size:")?"emulator-cover":"emulator";
            }
        }
        Scan.Report r=s.report(density,safe,folds,required,prev,tracked);
        if(system)GestureEvidence.apply(s,r);
        else if(navBar)s.checkNavigationBar(r);
        if(checkFields)s.fields.inspect(r);
        if(position)s.position.compare(top.position,prev.position,r);
        if(restore){
            Scan initial=Scan.read(tree(load(restoreStart)),pkg,false,false,false,false,false,new Scan.Extras(true,false,false,true));
            s.checkRestore(prev,initial,point,r);
        } else if(detail)s.detail.compare(prev.detail,point,r);
        if(keepState)s.continuity.compare(prev.continuity,r);
        if(actions)s.compareActions(prev,r);
        if(reveal!=null)s.reveal(Scan.read(tree(load(reveal)),pkg,false,true,false,false,false,new Scan.Extras(false,false,navBar)),r);
        if(edgeWait>0 && r.navigationBar!=null && r.folds!=null && r.unknown.isEmpty()){
            System.err.println("已记录首屏。请在 "+edgeWait+" 秒内滚动列表，保持屏幕姿态和窗口不变。");
            Thread.sleep(edgeWait*1000L);
            if(!metadata.equals(adb(serial,META)))throw new IllegalArgumentException("滚动期间窗口条件变化，请重试");
            String latest=gestures?adb(serial,GestureEvidence.CAPTURE):null;
            Scan scrolled=Scan.read(tree(adb(serial,"uiautomator dump /dev/tty")),pkg,false,false,false,false,false,
                    new Scan.Extras(false,false,true,false,true,system));
            if(gestures && latest.equals(adb(serial,GestureEvidence.CAPTURE)))scrolled.attachGestures(latest);
            if(!metadata.equals(adb(serial,META)))throw new IllegalArgumentException("滚动后采集时窗口条件变化，请重试");
            s.checkEdges(scrolled,r);
        }
        if(edgeAfter!=null){
            Scan later=Scan.read(tree(load(edgeAfter)),pkg,false,false,false,false,false,
                new Scan.Extras(false,false,true,false,true,system));
            if(laterFrame!=null)later.attachGestures(load(laterFrame));
            s.checkEdges(later,r);
        }
        if(keepFocus)s.keepFocus(prev,r);
        if(focus!=null)s.expectFocus(focus,r);
        if(keyboard || ime!=null)KeyboardEvidence.inspect(s,r,input);
        if (pixels!=null) {
            if(input!=null && input.mode().equals("FULLSCREEN")){
                r.unknown.add("输入法占满屏幕，未对底层应用进行字形检查");
                r.status=r.status();
            }else Visual.inspect(s,r,pixels);
        }
        if (delay!=0) r.requireTransition(prev,s,first,metadata);
        r.source=xml!=null?"replay":"adb";
        r.foldSource=foldSource;
        return r;
    }
    public static void main(String[] args) {
        if (args.length==0 || Arrays.asList(args).contains("--help")) { System.out.print(HELP); return; }
        try {
            if (args[0].equals("--batch")) {
                if (args.length!=2 && !(args.length==4 && args[2].equals("--jobs")))
                    throw new IllegalArgumentException(HELP);
                int jobs=args.length==4?Integer.parseInt(args[3]):2;
                int result=Batch.run(Path.of(args[1]),jobs,System.out);
                if(result!=0) System.exit(result);
                return;
            }
            Scan.Report report=run(args);
            System.out.println(new GsonBuilder().setPrettyPrinting().create().toJson(report));
            if (!report.status.equals("clear")) System.exit(report.status.equals("issues")?1:2);
        } catch (IllegalArgumentException e) {
            System.err.println(e.getMessage()); System.exit(2);
        } catch (Exception e) {
            System.err.println("采集失败，请检查设备、文件和 XML 格式 ("+e.getClass().getSimpleName()+")"); System.exit(2);
        }
    }
}
