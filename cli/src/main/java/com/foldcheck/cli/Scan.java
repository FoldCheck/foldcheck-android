package com.foldcheck.cli;

import com.foldcheck.core.Geometry;
import com.foldcheck.core.Geometry.*;
import java.io.StringReader;
import java.util.*;
import java.util.regex.*;
import javax.xml.stream.*;

/** One UIAutomator capture. Values are ephemeral and never part of the report. */
final class Scan {
    private static final Pattern BOUNDS=Pattern.compile("\\[(-?\\d+),(-?\\d+)\\]\\[(-?\\d+),(-?\\d+)\\]");
    private static final int MAX_NODES=30000;
    private final String pkg;
    private final Map<String,String> values=new HashMap<>();
    private final Map<String,Node> unique=new HashMap<>();
    private final Set<String> duplicates=new HashSet<>();
    private final Map<String,Box> composeTargets=new HashMap<>();
    private final Set<String> composeCaptions=new HashSet<>();
    final List<Node> labels=new ArrayList<>();
    final List<Node> nodes=new ArrayList<>();
    Box window;
    int rotation=-1;
    private int inaccessible;
    private final Set<String> focusSignals=new HashSet<>();
    private final List<Node> focused=new ArrayList<>();

    Continuity continuity;
    ReadingEvidence detail;
    ListPosition position;
    EdgeEvidence edge;
    List<Node> drags;
    GestureEvidence.Axes axes;
    GestureEvidence.State system;
    void attachGestures(String data){attachGestures(data,List.of());}
    void attachGestures(String data,List<GestureEvidence.Point> marked){
        axes.choose(this,marked);
        system=GestureEvidence.read(data,this,pkg,navigationBars);
        if(system!=null)navigationBars=List.of(system.navigation());
    }
    record Extras(boolean detail,boolean position,boolean bar,boolean restore,boolean edge,boolean gestures) {
        Extras(boolean detail,boolean position,boolean bar,boolean restore,boolean edge){this(detail,position,bar,restore,edge,false);}
        Extras(boolean detail,boolean position,boolean bar,boolean restore){this(detail,position,bar,restore,false);}
        Extras(boolean detail,boolean position,boolean bar){this(detail,position,bar,false);}
        static final Extras NONE=new Extras(false,false,false);
    }
    private List<Box> navigationBars;
    FieldEvidence fields;
    private ActionIndex actions;
    ScrollEvidence scroll;
    Set<String> plainLabels;
    private Scan(String pkg) { this.pkg=pkg; }

    static Scan read(String xml,String pkg) throws XMLStreamException {
        return read(xml,pkg,false);
    }

    static Scan read(String xml,String pkg,boolean compareActions) throws XMLStreamException {
        return read(xml,pkg,compareActions,false);
    }
    static Scan read(String xml,String pkg,boolean compareActions,boolean withScroll) throws XMLStreamException {
        return read(xml,pkg,compareActions,withScroll,false);
    }
    static Scan read(String xml,String pkg,boolean compareActions,boolean withScroll,boolean ink) throws XMLStreamException {
        return read(xml,pkg,compareActions,withScroll,ink,false);
    }
    static Scan read(String xml,String pkg,boolean compareActions,boolean withScroll,boolean ink,boolean keepState) throws XMLStreamException {
        return read(xml,pkg,compareActions,withScroll,ink,keepState,false);
    }
    static Scan read(String xml,String pkg,boolean compareActions,boolean withScroll,boolean ink,boolean keepState,boolean checkFields) throws XMLStreamException {
        return read(xml,pkg,compareActions,withScroll,ink,keepState,checkFields,Extras.NONE);
    }
    static Scan read(String xml,String pkg,boolean compareActions,boolean withScroll,boolean ink,boolean keepState,boolean checkFields,Extras extra) throws XMLStreamException {
        if (xml.length()>16*1024*1024) throw new IllegalArgumentException("界面树过大");
        Scan scan=new Scan(pkg);
        if(extra.bar || extra.gestures)scan.navigationBars=new ArrayList<>();
        if(extra.gestures){scan.drags=new ArrayList<>();scan.axes=new GestureEvidence.Axes();}
        if(extra.edge)scan.edge=new EdgeEvidence();
        if(checkFields)scan.fields=new FieldEvidence();
        if(extra.detail)scan.detail=new ReadingEvidence(extra.restore);
        if(extra.position)scan.position=new ListPosition();
        if(keepState)scan.continuity=new Continuity();
        if(compareActions)scan.actions=new ActionIndex();
        if(withScroll)scan.scroll=new ScrollEvidence();
        if(ink)scan.plainLabels=new HashSet<>();
        XMLInputFactory factory=XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD,false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES,false);
        XMLStreamReader r=factory.createXMLStreamReader(new StringReader(xml));
        try {
            String[] paths=new String[130];
            boolean[] hidden=new boolean[130], compose=new boolean[130];
            int depth=0, total=0;
            while (r.hasNext()) {
                int event=r.next();
                if (event==XMLStreamConstants.DTD) throw new IllegalArgumentException("禁止 DTD");
                if (event==XMLStreamConstants.END_ELEMENT) { depth--; continue; }
                if (event!=XMLStreamConstants.START_ELEMENT) continue;
                if (++depth>128 || ++total>MAX_NODES) throw new IllegalArgumentException("界面树过深或过大");
                if (depth==1 && r.getLocalName().equals("hierarchy")) {
                    paths[depth]="";
                    String rotation=attr(r,"rotation");
                    if (rotation.matches("[0-3]")) scan.rotation=Integer.parseInt(rotation);
                    continue;
                }
                if (depth<2 || !r.getLocalName().equals("node")) throw new IllegalArgumentException("需要 UIAutomator XML");
                paths[depth]=paths[depth-1]+"/"+total;
                hidden[depth]=hidden[depth-1] || attr(r,"visible-to-user").equals("false");
                boolean inApp=!hidden[depth] && attr(r,"package").equals(pkg);
                if(extra.detail)scan.detail.enter(r,depth,paths[depth],inApp);
                if(extra.position)scan.position.enter(r,depth,inApp);
                if(!inApp) continue;
                compose[depth]=compose[depth-1] || attr(r,"class").equals("androidx.compose.ui.platform.ComposeView");
                scan.visit(r,paths[depth],compose[depth],depth);
            }
        } finally { r.close(); }
        if(scan.axes!=null)scan.axes.finish(scan);
        if (scan.window==null || scan.nodes.isEmpty()) throw new IllegalArgumentException("未看到目标应用的可检查控件，请确认前台页面与包名");
        return scan;
    }
    private static String attr(XMLStreamReader r,String key) {
        return Objects.toString(r.getAttributeValue(null,key),"");
    }
    private void visit(XMLStreamReader r,String path,boolean compose,int depth) {
        Matcher m=BOUNDS.matcher(attr(r,"bounds"));
        if (!m.matches()) throw new IllegalArgumentException("无效控件坐标");
        int l=Integer.parseInt(m.group(1)),t=Integer.parseInt(m.group(2));
        int right=Integer.parseInt(m.group(3)),bottom=Integer.parseInt(m.group(4));
        if (right<=l || bottom<=t) {
            if(edge!=null && edge.clippedRole(r,depth))return;
            if(fields!=null && attr(r,"class").endsWith(".Spinner"))fields.picker(path);
            inaccessible++;
            return;
        }
        Box b=new Box(l,t,right,bottom);
        if (window==null) window=b;
        if(navigationBars!=null && "android:id/navigationBarBackground".equals(attr(r,"resource-id")))
            navigationBars.add(b);
        String type=attr(r,"class");
        boolean editable=type.endsWith("EditText") || attr(r,"editable").equals("true");
        boolean list=type.endsWith("RecyclerView") || type.endsWith("ListView") || type.endsWith("ScrollView")
                || type.endsWith("ViewPager") || type.endsWith("ViewPager2");
        boolean tap=!list && !attr(r,"enabled").equals("false") &&
                (editable || attr(r,"clickable").equals("true") || attr(r,"long-clickable").equals("true"));
        String text=attr(r,"text");
        if(position!=null)position.collect(r,depth,b,type,tap,text);
        if(detail!=null)detail.collect(depth,type,text,b);
        if (type.endsWith("SurfaceView") || type.endsWith("WebView") || type.endsWith("TextureView")) inaccessible++;
        if (compose) {
            String parent=path.substring(0,path.lastIndexOf('/'));
            if (tap && type.equals("android.view.View")) composeTargets.put(path,b);
            if (!tap && type.equals("android.widget.TextView") && composeTargets.containsKey(parent)
                    && composeTargets.get(parent).contains(b)) composeCaptions.add(path);
        }
        boolean drag=drags!=null && !"false".equals(attr(r,"enabled")) && (type.equals("android.widget.SeekBar") ||
            (type.equals("android.widget.HorizontalScrollView") && "true".equals(attr(r,"scrollable"))));
        if(axes!=null)axes.child(path,b);
        boolean strip=axes!=null && compose && type.equals("android.view.View") && text.isBlank() &&
            !"false".equals(attr(r,"enabled")) && "true".equals(attr(r,"scrollable"));
        boolean generic=axes!=null && !compose && type.equals("android.view.View") &&
            text.isBlank() && attr(r,"content-desc").isBlank() && !"false".equals(attr(r,"enabled")) &&
            b.area()>=window.area()/3 && !attr(r,"resource-id").startsWith("android:id/");
        if(!generic && !strip && !drag && edge==null && fields==null && continuity==null && actions==null && scroll==null && !tap && text.isBlank())return;
        String id=attr(r,"resource-id");
        Node n=new Node(id.isBlank()?type+"@"+path:id,path,b,tap);
        if(generic)axes.opaque.put(path,n);
        if(strip)axes.start(n);
        if(drag)drags.add(n);
        if(edge!=null)edge.collect(r,depth,n,compose,editable);
        if(fields!=null && !attr(r,"password").equals("true"))fields.collect(n,editable,type,!text.isBlank());
        if(continuity!=null)continuity.collect(r,depth,n,list,editable);
        if(scroll!=null)scroll.collect(r,depth,n,list,editable,compose);
        if(actions!=null)actions.collect(r,depth,n,list,editable);
        if (!tap && !drag && text.isBlank()) return;
        nodes.add(n);
        String focus=attr(r,"focused");
        if(focus.equals("true"))focused.add(n);
        if(focus.equals("true") || focus.equals("false"))focusSignals.add(path);
        if(plainLabels!=null && !tap && !editable && !attr(r,"password").equals("true") && type.endsWith("TextView"))
            plainLabels.add(path);
        if (tap && type.endsWith(".Button") && !attr(r,"password").equals("true")
                && text.matches("[a-zA-Z0-9]{2,12}")) labels.add(n);
        if (id.isBlank()) return;
        if (unique.putIfAbsent(id,n)!=null) duplicates.add(id);
        if (editable && !attr(r,"password").equals("true")) values.put(id,text);
        else if (attr(r,"checkable").equals("true")) values.put(id,attr(r,"checked"));
    }

    void checkRestore(Scan previous,Scan initial,ReadingEvidence.Point point,Report r){
        boolean compatible=pkg.equals(initial.pkg) && pkg.equals(previous.pkg) && rotation>=0 &&
            rotation==initial.rotation && window.equals(initial.window) && inaccessible==0 &&
            initial.inaccessible==0 && previous.inaccessible==0;
        detail.restore(previous.detail,initial.detail,point,compatible,r);
    }

    void keepNavigationWarning(Report r){
        if(navigationBars!=null && !navigationBars.isEmpty())checkNavigationBar(r);
    }
    void checkNavigationBar(Report r){
        Box b=navigationBars.size()==1?navigationBars.get(0):null;
        boolean bottom=b!=null && b.left==window.left && b.right==window.right &&
            b.bottom==window.bottom && b.top>window.top;
        boolean side=b!=null && b.top==window.top && b.bottom==window.bottom &&
            (b.left==window.left || b.right==window.right) && b.width()<window.width();
        if(b==null || !window.contains(b) || !(bottom || side)){
            r.unknown.add("未获得唯一有效的系统导航栏区域，无法核对其遮挡风险");
        }else{
            r.navigationBar=b;
            for(Node n:nodes)if(n.interactive && b.intersects(n.bounds)){
                r.issues.add(new Issue("NAV_BAR",n,null,null));
                r.fixes.put("NAV_BAR","操作区进入系统导航栏范围。让列表视口避开导航栏，横屏时也要考虑左右边缘。请滚动后复核能否完整操作。");
            }
        }
        r.status=r.status();
    }

    void compareActions(Scan before,Report r){
        if(actions==null || before==null || before.actions==null || !pkg.equals(before.pkg))
            throw new IllegalArgumentException("操作对比需要同一应用的前后记录");
        actions.compare(before.actions,r);
    }

    void checkEdges(Scan later,Report report){
        boolean compatible=pkg.equals(later.pkg) && rotation>=0 && rotation==later.rotation &&
            window.equals(later.window) && inaccessible==0 && later.inaccessible==0 &&
            report.folds!=null && report.unknown.isEmpty() && report.navigationBar!=null &&
            List.of(report.navigationBar).equals(later.navigationBars) &&
            (report.gestures==null || report.gestures.same(later.system));
        edge.apply(report,later,compatible);
    }

    void reveal(Scan later,Report report){
        if(rotation<0 || rotation!=later.rotation || !window.equals(later.window) || later.inaccessible>0 ||
                !pkg.equals(later.pkg) || report.folds==null || !report.unknown.isEmpty()){
            report.unknown.add("滚动复核要求同一应用、窗口、方向和完整界面");
            report.status=report.status();
            return;
        }
        if(report.navigationBar!=null && !List.of(report.navigationBar).equals(later.navigationBars)){
            report.unknown.add("滚动复核要求系统导航栏位置保持一致");
            report.status=report.status();
            return;
        }
        scroll.apply(report,later);
    }

    void keepFocus(Scan before,Report r){
        if(before.focused.size()!=1){
            r.unknown.add("原始页面没有唯一的输入焦点");
            r.status=r.status();
            return;
        }
        Node field=before.focused.get(0);
        if(before.unique.get(field.id)!=field || before.duplicates.contains(field.id)){
            r.unknown.add("原始焦点缺少可用于跨窗口比较的唯一标识");
            r.status=r.status();
            return;
        }
        expectFocus(field.id,r);
    }

    void expectFocus(String expected,Report report){
        Node field=unique.get(expected);
        if(field==null){
            if(report.issues.stream().noneMatch(i->i.code.equals("MISSING") && i.node.id.equals(expected))){
                report.issues.add(missing(expected));
                report.fixes.put("MISSING","找不到预期输入框，请检查页面、滚动位置和控件标识");
            }
        }else if(duplicates.contains(expected) || focused.size()>1 || !focusSignals.contains(field.path)){
            report.unknown.add("输入焦点记录缺失或不唯一");
        }else{
            Node now=focused.isEmpty()?null:focused.get(0);
            report.expectedFocus=expected;
            if(now!=null)report.currentFocus=now.id;
            if(now!=field){
                report.issues.add(new Issue("FOCUS_CHANGED",field,now,null));
                report.fixes.put("FOCUS_CHANGED","焦点已离开指定控件，后续输入可能写错字段。重建后按唯一标识恢复原输入框和光标。");
            }
        }
        report.status=report.status();
    }

    static final class Report {
        String expectedFocus,currentFocus;
        KeyboardEvidence.State keyboard;
        Continuity.Summary continuity;
        ReadingEvidence.Summary detail;
        ListPosition.Summary position;
        Box navigationBar;
        GestureEvidence.State gestures;
        Integer fieldsInspected,fieldCaptions;
        String status, packageName, source, foldSource;
        int inspected, rotation, visualChecked, visualUnknown;
        float density;
        Box safe;
        List<Fold> folds;
        List<Box> available;
        List<Issue> issues;
        final List<String> unknown=new ArrayList<>();
        List<Issue> groupedLabels;
        Map<Integer,FoldInk.Result> ink;
        List<ScrollEvidence.Revealed> revealedTargets;
        List<EdgeEvidence.Check> edgeChecks;
        Integer edgeInertRoles;
        final Map<String,String> fixes=new LinkedHashMap<>();
        Box previousWindow;
        Integer previousRotation,actionsCompared,actionsWithoutKey;
        void requireTransition(Scan before,Scan after,String first,String last) {
            previousWindow=before.window;
            previousRotation=before.rotation;
            if (before.rotation==after.rotation && before.window.equals(after.window) && first.equals(last))
                unknown.add("没有观察到姿态、旋转或窗口尺寸变化");
            status=status();
        }
        String status() {
            return !unknown.isEmpty() ? "incomplete" : issues.isEmpty() ? "clear" : "issues";
        }
    }

    Report report(float density,Box override,List<Fold> folds,List<String> required,Scan before,List<String> tracked) {
        Report r=new Report();
        r.packageName=pkg;
        r.density=density;
        r.inspected=nodes.size();
        r.rotation=rotation;
        r.safe=override==null?window:override;
        if (!window.intersects(r.safe)) throw new IllegalArgumentException("安全区不在当前应用窗口内");
        r.folds=folds;
        if (folds==null) r.unknown.add("缺少折叠信号，未判断跨缝问题");
        if (inaccessible>0) r.unknown.add("未完整覆盖的无效边界或自绘区域数 "+inaccessible);
        List<Fold> known=folds==null?List.of():folds;
        r.available=Geometry.panes(r.safe,known);
        r.issues=Geometry.inspect(r.safe,density,known,nodes);
        // A clickable Compose surface can expose its own readout as a second node.
        // Keep the child coordinates for review. Count only one risk for the same
        // fold, and never group a separate action or a label outside its parent.
        if (!composeCaptions.isEmpty()) {
            var labels=new ArrayList<Issue>();
            r.issues.removeIf(i -> {
                if (i.fold==null || !composeCaptions.contains(i.node.path)) return false;
                String parent=i.node.path.substring(0,i.node.path.lastIndexOf('/'));
                Box target=composeTargets.get(parent);
                if (target==null || !r.safe.intersects(target) || !i.fold.crosses(target)) return false;
                labels.add(i);
                return true;
            });
            if(!labels.isEmpty()) r.groupedLabels=labels;
        }
        for (String id:required) {
            if (!unique.containsKey(id)) r.issues.add(missing(id));
            else if (duplicates.contains(id)) r.unknown.add("控件标识重复 "+id);
        }
        for (String id:tracked) {
            if (before==null || !before.pkg.equals(pkg) || duplicates.contains(id) || before.duplicates.contains(id)
                    || !before.values.containsKey(id)) {
                r.unknown.add("无法比较原始状态 "+id);
            } else if (!unique.containsKey(id)) {
                if (!required.contains(id)) r.issues.add(missing(id));
            } else if (!values.containsKey(id)) {
                r.unknown.add("无法比较当前状态 "+id);
            } else if (!before.values.get(id).equals(values.get(id))) {
                r.issues.add(new Issue("STATE_CHANGED",unique.get(id),null,null));
            }
        }
        for (Issue issue:r.issues) r.fixes.put(issue.code,switch (issue.code) {
            case "SEAM","HINGE" -> "将控件放进同一个可用分区，按窗口实际折叠位置重新布局";
            case "CLIPPED","OUTSIDE" -> "去掉固定宽度，按可用区测量，长内容使用滚动容器";
            case "SMALL_TARGET" -> "复核实际触摸区域，目标宽高至少 48dp，可扩大点击区域";
            case "OVERLAP" -> "检查两个控件的点击顺序与边界，按行排列或分栏";
            case "STATE_CHANGED" -> "检查折叠时的重建逻辑，用稳定 ID 恢复原有输入或勾选";
            case "MISSING" -> "复核目标页和滚动位置，确认指定控件仍能访问";
            default -> "复核布局";
        });
        r.status=r.status();
        return r;
    }
    static Issue missing(String id) {
        return new Issue("MISSING",new Node(id,"",null,false),null,null);
    }
}
