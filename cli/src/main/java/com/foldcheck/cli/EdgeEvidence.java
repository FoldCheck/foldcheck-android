package com.foldcheck.cli;

import com.foldcheck.core.Geometry;
import com.foldcheck.core.Geometry.*;
import javax.xml.stream.XMLStreamReader;
import java.util.*;

/**
 * Optional, non-destructive follow-up to small targets and navigation-bar intersections.
 * Never infers that a tap worked. Private UI labels participate only in this comparison.
 */
final class EdgeEvidence {
    record Check(Box before,Box after,String result,int anchors) {}
    private record Control(String role,String resource,boolean nested,boolean selected) {}
    private record Key(Control control,List<String> text,List<String> descriptions) {}
    private static final class Row {
        final Box box,viewport;
        int actionDepth;
        final List<String> text=new ArrayList<>(),desc=new ArrayList<>();
        Node target;
        Control control;
        boolean invalid;
        Row(Box b,Box v){box=b;viewport=v;}
        boolean valid(){return !invalid && target!=null && !text.isEmpty();}
        Key key(){return new Key(control,text,desc);}
        boolean complete(Box v){
            return valid() && v.contains(box) && v.contains(target.bounds) && box.top>v.top && box.bottom<v.bottom;
        }
    }
    private static final class Column {
        final Box viewport;
        final List<Row> rows=new ArrayList<>();
        boolean invalid;
        Column(Box b){viewport=b;}
        Map<Key,Integer> byLabel(){
            Map<Key,Integer> index=new HashMap<>();
            for(int i=0;i<rows.size();i++)if(rows.get(i).valid())
                index.merge(rows.get(i).key(),i,(a,b)->-1);
            return index;
        }
    }
    private final Map<Box,Column> columns=new LinkedHashMap<>();
    private final Column[] parent=new Column[130];
    private final Row[] current=new Row[130];
    private static String get(XMLStreamReader x,String name){
        return Objects.toString(x.getAttributeValue(null,name),"");
    }
    private static boolean yes(XMLStreamReader x,String field){return "true".equals(get(x,field));}
    // Compose can expose an empty Button role below an actual, clipped clickable
    // parent. Never ignore a non-empty, interactive or independently labelled child.
    private int inertRoles;
    boolean clippedRole(XMLStreamReader x,int depth){
        Row r=current[depth-1];
        current[depth]=null; parent[depth]=null;
        if(r==null || r.target==null || depth!=r.actionDepth+1 || !"android.widget.Button".equals(get(x,"class")) ||
            !"[0,0][0,0]".equals(get(x,"bounds")) || !get(x,"resource-id").isEmpty() ||
            !get(x,"text").isEmpty() || !get(x,"content-desc").isEmpty() || yes(x,"clickable") ||
            yes(x,"focusable") || yes(x,"long-clickable") || yes(x,"checkable") || yes(x,"password") ||
            yes(x,"editable") || yes(x,"scrollable"))return false;
        Box b=r.target.bounds;
        if(b.top>r.viewport.top && b.bottom<r.viewport.bottom)return false;
        inertRoles++;
        return true;
    }
    void collect(XMLStreamReader x,int depth,Node node,boolean compose,boolean editable){
        current[depth]=null;
        parent[depth]=null;
        if(!compose)return;
        Row r=current[depth-1];
        String type=get(x,"class");
        if(yes(x,"scrollable")){
            if(r!=null){r.invalid=true;return;}
            if(!node.interactive && type.equals("android.view.View")){
                Column c=new Column(node.bounds);
                Column prior=columns.putIfAbsent(node.bounds,c);
                if(prior==null)parent[depth]=c;else prior.invalid=true;
            }
            return;
        }
        Column col=parent[depth-1];
        if(col!=null){
            r=new Row(node.bounds,col.viewport);
            col.rows.add(r);
            if(!type.equals("android.view.View"))r.invalid=true;
        }
        if(r==null)return;
        current[depth]=r;
        if(editable || yes(x,"password") || yes(x,"checkable") || yes(x,"long-clickable") && !yes(x,"clickable")){
            r.invalid=true;return;
        }
        if(yes(x,"clickable")){
            if(r.target!=null || !node.interactive){r.invalid=true;return;}
            r.target=node;r.actionDepth=depth;
            r.control=new Control(type,get(x,"resource-id"),col==null,yes(x,"selected"));
        }
        String text=get(x,"text"),desc=get(x,"content-desc");
        if(!text.isBlank())r.text.add(text);
        if(!desc.isBlank())r.desc.add(desc);
    }
    private static boolean sameX(Box a,Box b){return a.left==b.left && a.right==b.right;}
    private static boolean translated(Box x,Box y,long dy){
        return sameX(x,y) && (long)x.top+dy==y.top && (long)x.bottom+dy==y.bottom;
    }
    private static boolean continued(List<String> a,List<String> b,boolean top){
        if(a.size()>b.size())return false;
        int i=top?b.size()-a.size():0;
        return a.equals(b.subList(i,i+a.size()));
    }
    private static boolean movedEdge(Box a,Box b,long dy,Box viewport) {
        if(!sameX(a,b))return false;
        if(dy>0)return a.top<=viewport.top && a.bottom>viewport.top &&
            (long)a.bottom+dy==b.bottom && (long)b.top-dy<viewport.top;
        return a.bottom>=viewport.bottom && a.top<viewport.bottom &&
            (long)a.top+dy==b.top && (long)b.bottom-dy>viewport.bottom;
    }
    private static void match(Column a,Column b,Set<Node> unsafe,Box bar,int min,Map<Node,Check> result){
        if(a.invalid || b.invalid || a.rows.isEmpty() || b.rows.isEmpty())return;
        Map<Key,Integer> one=a.byLabel(),two=b.byLabel();
        Box v=a.viewport;
        boolean same=a.rows.size()==b.rows.size();
        if(same)for(int i=0;i<a.rows.size();i++){
            Row x=a.rows.get(i),y=b.rows.get(i);
            if(!x.box.equals(y.box) || !x.key().equals(y.key()) ||
                x.valid()!=y.valid() || x.valid() && !x.target.bounds.equals(y.target.bounds)){same=false;break;}
        }
        if(same){
            for(Row r:a.rows)if(r.valid() && one.get(r.key())>=0 && two.get(r.key())>=0)
                result.put(r.target,new Check(r.target.bounds,r.target.bounds,"PERSISTS",0));
            return;
        }
        // All mutually visible unique rows must move by one common offset in both
        // pixels and item order. A neighbouring row must also identify the edge.
        int count=0,shift=0;
        long dy=0;
        Set<Integer> anchors=new HashSet<>();
        for(var e:one.entrySet()){
            int i=e.getValue(),j=two.getOrDefault(e.getKey(),-1);
            if(i<0 || j<0)continue;
            Row x=a.rows.get(i),y=b.rows.get(j);
            if(!x.complete(v) || !y.complete(v))continue;
            long delta=(long)y.box.top-x.box.top;
            if(delta==0 || count>0 && (dy!=delta || shift!=j-i) ||
                    !translated(x.box,y.box,delta) || !translated(x.target.bounds,y.target.bounds,delta))return;
            dy=delta;shift=j-i;count++;anchors.add(i);
        }
        if(count<2)return;
        boolean top=dy>0;
        int i=top?0:a.rows.size()-1,j=i+shift;
        if(!anchors.contains(i+(top?1:-1)) || j<0 || j>=b.rows.size())return;
        Row x=a.rows.get(i),y=b.rows.get(j);
        if(!x.valid() || !y.complete(v) || one.get(x.key())!=i || two.get(y.key())!=j ||
                !x.control.equals(y.control) || !continued(x.text,y.text,top) || !continued(x.desc,y.desc,top))return;
        Box old=x.target.bounds,now=y.target.bounds;
        if(!movedEdge(x.box,y.box,dy,v) || !movedEdge(old,now,dy,v))return;
        if(now.height()<min || now.width()<min || bar.intersects(now) || unsafe.contains(y.target))return;
        result.put(x.target,new Check(old,now,"EXPOSED",count));
    }
    void apply(Scan.Report r,Scan later,boolean compatible){
        if(inertRoles+later.edge.inertRoles>0)r.edgeInertRoles=inertRoles+later.edge.inertRoles;
        Set<Node> requested=new LinkedHashSet<>();
        for(Issue i:r.issues)if(i.code.equals("SMALL_TARGET") || i.code.equals("NAV_BAR") || i.code.equals("GESTURE_BAR"))requested.add(i.node);
        Map<Node,Check> matched=new IdentityHashMap<>();
        if(compatible && !requested.isEmpty()){
            Set<Node> unsafe=Collections.newSetFromMap(new IdentityHashMap<>());
            for(Issue i:Geometry.inspect(r.safe,r.density,r.folds,later.nodes)){
                unsafe.add(i.node);
                if(i.other!=null)unsafe.add(i.other);
            }
            for(Column col:columns.values()){
                Column next=later.edge.columns.get(col.viewport);
                if(next!=null)match(col,next,unsafe,r.gestures==null?r.navigationBar:r.gestures.mandatory(),Geometry.minTarget(r.density),matched);
            }
        }
        r.edgeChecks=new ArrayList<>();
        boolean uncertain=!compatible;
        for(Node n:requested){
            Check value=matched.get(n);
            if(value==null){value=new Check(n.bounds,null,"UNKNOWN",0);uncertain=true;}
            r.edgeChecks.add(value);
        }
        if(uncertain)r.unknown.add("无法核实滚动后的同一操作。请使用同一窗口和系统栏，保留相邻条目并复查按钮。");
        r.status=r.status();
    }
}
