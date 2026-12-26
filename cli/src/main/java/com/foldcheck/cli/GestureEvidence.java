package com.foldcheck.cli;

import com.foldcheck.core.Geometry.*;
import java.util.*;
import java.util.regex.*;

/** The navigation surface, mandatory gesture region and intercepted taps are different.
 * Accept one supported full-screen insets group, with no active IME or app exclusions. */
final class GestureEvidence {
    static final String CAPTURE="dumpsys window displays | grep -E '^[[:space:]]*(Display: mDisplayId=|mCurrentFocus=|mSystemGestureExclusion=|DisplayFrames w=|InsetsSource id=[^ ]+ type=(navigationBars|systemGestures|mandatorySystemGestures|tappableElement|ime) )'";
    private static final Pattern WINDOW=Pattern.compile("mCurrentFocus=Window\\{[0-9a-fA-F]+ u[0-9]+ ([^ /]+)/[^ }]+}");
    private static final Pattern DISPLAY=Pattern.compile("DisplayFrames w=(\\d+) h=(\\d+) r=([0-3])");
    private static final Pattern INSET=Pattern.compile("InsetsSource id=([a-fA-F0-9]{1,8}) type=(\\w+) frame=\\[(\\d+),(\\d+)]\\[(\\d+),(\\d+)] visible=(true|false) flags=[A-Z_|]* sideHint=(\\w+) boundingRects=null");
    /** Compose can expose a LazyRow as a plain scrollable View. Use direct
     * children only. A mixed grid, single child or ambiguous order stays unknown. */
    record Point(int x,int y) {
        static Point parse(String value){
            if(!value.matches("[0-9]{1,7},[0-9]{1,7}"))throw new IllegalArgumentException("横滑控件位置应为屏幕坐标 x,y");
            int i=value.indexOf(',');
            return new Point(Integer.parseInt(value.substring(0,i)),Integer.parseInt(value.substring(i+1)));
        }
        boolean in(Box b){return x>=b.left && x<b.right && y>=b.top && y<b.bottom;}
    }
    static final class Axes {
        final Map<String,Node> opaque=new LinkedHashMap<>();
        int unresolved,declared;
        void choose(Scan scan,List<Point> points){
            Set<Node> seen=new HashSet<>();
            for(Point point:points){
                Node target=null;
                for(Node n:opaque.values())if(point.in(n.bounds)){
                    if(target!=null){target=null;break;}
                    target=n;
                }
                if(target==null || !seen.add(target)){unresolved++;continue;}
                scan.drags.add(target);
                declared++;
            }
        }
        private final Map<String,Strip> strips=new LinkedHashMap<>();
        int inferred;
        final List<Box> ambiguous=new ArrayList<>();
        void child(String path,Box b){
            if(strips.isEmpty() && opaque.isEmpty())return;
            String key=path.substring(0,path.lastIndexOf('/'));
            opaque.remove(key);
            Strip parent=strips.get(key);
            if(parent!=null && parent.node.bounds.intersects(b))parent.add(b);
        }
        void start(Node node){strips.put(node.path,new Strip(node));}
        void finish(Scan scan){
            for(Strip strip:strips.values()){
                if(strip.previous!=null && strip.horizontal && strip.dx!=0){
                    inferred++;
                    scan.drags.add(strip.node);
                    if(!strip.node.interactive)scan.nodes.add(strip.node);
                }else if(!strip.vertical || strip.dy==0)ambiguous.add(strip.node.bounds);
            }
            for(Node n:opaque.values())if(!n.interactive)scan.nodes.add(n);
            strips.clear();
        }
    }
    private static final class Strip {
        final Node node;
        Box previous;
        int dx,dy,l,t,r,b;
        boolean horizontal=true,vertical=true;
        Strip(Node node){
            this.node=node;
            Box area=node.bounds;
            l=area.left;t=area.top;r=area.right;b=area.bottom;
        }
        void add(Box box){
            l=Math.max(l,box.left);t=Math.max(t,box.top);
            r=Math.min(r,box.right);b=Math.min(b,box.bottom);
            if(previous!=null){
                int x=previous.right<=box.left?1:box.right<=previous.left?-1:0;
                int y=previous.bottom<=box.top?1:box.bottom<=previous.top?-1:0;
                horizontal &= t<b && x!=0 && (dx==0 || dx==x);
                vertical &= l<r && y!=0 && (dy==0 || dy==y);
                dx=x;dy=y;
            }
            previous=box;
        }
    }
    record Target(Box bounds,boolean left,boolean right,Box outsideBack) {
        static Target from(Box box,List<Box> back) {
            if(back.isEmpty())return new Target(box,false,false,box);
            int start=Math.max(box.left,back.get(0).right);
            int end=Math.min(box.right,back.get(1).left);
            return new Target(box,box.intersects(back.get(0)),box.intersects(back.get(1)),
                start<end?new Box(start,box.top,end,box.bottom):null);
        }
    }
    record State(String mode,Box navigation,Box mandatory,List<Box> back,int drags,int inferred,int declared,int opaque,List<Target> targets) {
        boolean same(State other){
            return other!=null && navigation.equals(other.navigation) && mandatory.equals(other.mandatory) &&
                back.equals(other.back) && mode.equals(other.mode);
        }
    }
    private record Source(int id,String type,Box frame,String side,boolean visible){}
    private static void require(boolean valid){ if(!valid)throw new IllegalArgumentException(); }
    private static Source source(String text){
        Matcher m=INSET.matcher(text);
        require(m.matches());
        int l=Integer.parseInt(m.group(3)),t=Integer.parseInt(m.group(4)),r=Integer.parseInt(m.group(5)),b=Integer.parseInt(m.group(6));
        Box box=l==0&&t==0&&r==0&&b==0?null:new Box(l,t,r,b);
        return new Source(Integer.parseUnsignedInt(m.group(1),16),m.group(2),box,m.group(8),Boolean.parseBoolean(m.group(7)));
    }
    private static Source part(Map<Integer,Source> parts,int id,String type){
        Source s=parts.get(id);
        require(s!=null && s.type.equals(type) && s.visible && (s.frame==null)==s.side.equals("NONE"));
        return s;
    }
    private static void edge(Source source,Box screen){
        Box b=source.frame;
        require(b!=null && screen.contains(b));
        boolean fullHeight=b.top==0 && b.bottom==screen.bottom && b.width()<screen.width();
        require(switch(source.side){
            case "LEFT" -> fullHeight && b.left==0;
            case "RIGHT" -> fullHeight && b.right==screen.right;
            case "BOTTOM" -> b.left==0 && b.right==screen.right && b.bottom==screen.bottom && b.top>0;
            default -> false;
        });
    }
    static State read(String text,Scan scan,String pkg,List<Box> backgrounds){
        if(text==null || text.length()>65536)return null;
        try{
            int displays=0,focus=0,exclusions=0,frames=0,ime=0,nav=0;
            Map<Integer,Source> parts=new HashMap<>();
            for(String raw:text.lines().toList()){
                String line=raw.trim();
                if(line.isEmpty())continue;
                if(line.startsWith("Display:")){
                    require(line.equals("Display: mDisplayId=0 (organized)") || line.equals("Display: mDisplayId=0"));
                    displays++;
                }else if(line.startsWith("mCurrentFocus=")){
                    Matcher m=WINDOW.matcher(line);
                    require(m.matches() && m.group(1).equals(pkg));focus++;
                }else if(line.startsWith("mSystemGestureExclusion=")){
                    require(line.equals("mSystemGestureExclusion=SkRegion()"));exclusions++;
                }else if(line.startsWith("DisplayFrames ")){
                    Matcher m=DISPLAY.matcher(line);
                    require(m.matches() && Integer.parseInt(m.group(3))==scan.rotation &&
                        new Box(0,0,Integer.parseInt(m.group(1)),Integer.parseInt(m.group(2))).equals(scan.window));
                    frames++;
                }else{
                    Source s=source(line);
                    require(parts.put(s.id,s)==null);
                    if(s.type.equals("ime")){ require(!s.visible);ime++; }
                    if(s.type.equals("navigationBars")){ require(nav==0 && (s.id&65535)==1);nav=s.id; }
                }
            }
            require(displays==1 && focus==1 && exclusions<=1 && frames==1 && ime==1 && nav!=0);
            int base=nav-1;
            Source bar=part(parts,nav,"navigationBars");
            Source taps=part(parts,base+6,"tappableElement");
            Source mandatory=part(parts,base+5,"mandatorySystemGestures");
            edge(bar,scan.window);edge(mandatory,scan.window);
            require(backgrounds.isEmpty() || backgrounds.equals(List.of(bar.frame)));
            require(mandatory.side.equals(bar.side) && mandatory.frame.contains(bar.frame));
            List<Box> sides=new ArrayList<>(2);
            for(int id:new int[]{base+4,base+36}){
                Source side=part(parts,id,"systemGestures");
                if(side.frame!=null){
                    edge(side,scan.window);
                    require(side.side.equals(id==base+4?"LEFT":"RIGHT"));
                    sides.add(side.frame);
                }
            }
            Set<Integer> owners=Set.of(nav,base+4,base+36,base+5,base+6);
            for(Source s:parts.values())if(!owners.contains(s.id) && !s.type.equals("ime")){
                require((s.type.equals("mandatorySystemGestures") || s.type.equals("tappableElement")) &&
                    s.side.equals("TOP") && s.frame!=null && s.frame.top==0 && scan.window.contains(s.frame));
            }
            if(taps.frame==null)require(exclusions==1 && sides.size()==2 && sides.get(0).right<sides.get(1).left && bar.side.equals("BOTTOM"));
            else require(sides.isEmpty() && taps.frame.equals(bar.frame) && taps.side.equals(bar.side));
            return new State(taps.frame==null?"GESTURES":"BUTTONS",bar.frame,mandatory.frame,List.copyOf(sides),scan.drags.size(),scan.axes.inferred,scan.axes.declared,scan.axes.opaque.size(),
                scan.drags.stream().map(n->Target.from(n.bounds,sides)).toList());
        }catch(IllegalArgumentException ex){return null;}
    }
    static void apply(Scan scan,Scan.Report r){
        State state=scan.system;
        if(state==null){
            scan.keepNavigationWarning(r);
            r.unknown.add("无法确认同一全屏窗口的系统手势范围。请收起键盘，检查导航方式、屏幕方向和手势排除区。");
        }else{
            r.gestures=state;
            r.navigationBar=state.navigation;
            if(!scan.axes.opaque.isEmpty())r.unknown.add("发现 "+scan.axes.opaque.size()+" 个没有可读子项的大面积视图，内部操作未测全。已知可横滑时可用 --drag-at x,y 核对外框。");
            if(scan.axes.unresolved>0)r.unknown.add("指定位置未找到唯一的大面积视图，或重复指定了同一视图");
            int uncertain=0;
            for(Box box:scan.axes.ambiguous)if(state.back.stream().anyMatch(box::intersects))uncertain++;
            if(uncertain!=0)r.unknown.add("有 "+uncertain+" 个贴近返回手势区的滚动控件无法从子项确定方向");
            for(Node n:scan.drags){
                for(Box b:state.back)if(b.intersects(n.bounds)){
                    r.issues.add(new Issue("BACK_GESTURE",n,null,null));
                    r.fixes.put("BACK_GESTURE","横向滑动区域和系统返回手势重合。为滑动控件预留左右手势区，再从两端向内滑动复查。");
                    break;
                }
            }
            Set<String> seen=new HashSet<>();
            for(List<Node> list:List.of(scan.nodes,scan.drags))for(Node n:list){
                if((n.interactive || list==scan.drags) && state.mandatory.intersects(n.bounds) && seen.add(n.path)){
                    boolean tap=state.mode.equals("BUTTONS") && state.navigation.intersects(n.bounds);
                    String code=tap?"NAV_BAR":"GESTURE_BAR";
                    r.issues.add(new Issue(code,n,null,null));
                    r.fixes.put(code,tap?"操作区进入系统按键范围。为导航栏预留空间后重新点按。":
                        "操作区靠近系统手势区。请复查滑动和点按，普通点按仍可能有效。");
                }
            }
        }
        r.status=r.status();
    }
}
