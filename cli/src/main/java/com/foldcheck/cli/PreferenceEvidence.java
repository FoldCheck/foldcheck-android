package com.foldcheck.cli;

import com.foldcheck.core.Geometry.*;
import javax.xml.stream.XMLStreamReader;
import java.util.*;

/** Confirm an anonymous, clipped preferences row only if other complete rows
 * establish a single scroll translation. The matched strings never leave memory. */
final class PreferenceEvidence {
    private record ListKey(Box viewport,String recycler) {}
    private record Key(ListKey list,String title) {}
    private static final class Row {
        final Node node;
        final ListKey list;
        String title,summary="",checked="";
        boolean invalid;
        Row(Node node,ListKey list){this.node=node;this.list=list;}
    }
    private final Box[] viewport=new Box[130];
    private final ListKey[] list=new ListKey[130];
    private final Row[] current=new Row[130];
    private final boolean[] unsupported=new boolean[130];
    private final Map<Key,Row> rows=new HashMap<>();
    private final Set<Key> duplicate=new HashSet<>();
    private static String get(XMLStreamReader r,String attr){
        return Objects.toString(r.getAttributeValue(null,attr),"");
    }
    void collect(XMLStreamReader r,int d,Node node,boolean container,boolean editable){
        String type=get(r,"class"),id=get(r,"resource-id");
        viewport[d]=viewport[d-1];list[d]=list[d-1];current[d]=current[d-1];
        unsupported[d]=unsupported[d-1];
        if(unsupported[d])return;
        if(get(r,"scrollable").equals("true")){
            if(!type.equals("android.widget.ScrollView") || viewport[d]!=null)unsupported[d]=true;
            else viewport[d]=node.bounds;
            return;
        }
        if(viewport[d]==null)return;
        if(container){
            if(type.endsWith(".RecyclerView") && list[d]==null && get(r,"scrollable").equals("false"))
                list[d]=new ListKey(viewport[d],id);
            else unsupported[d]=true;
            return;
        }
        if(list[d]==null)return;
        Row row=current[d];
        if(row!=null && (editable || node.interactive || "true".equals(get(r,"password")))){
            row.invalid=true;
            return;
        }
        if(row==null){
            if(node.interactive && id.isEmpty() && type.equals("android.widget.LinearLayout"))
                current[d]=new Row(node,list[d]);
            return;
        }
        if(id.equals("android:id/title") && type.equals("android.widget.TextView")){
            if(row.title!=null){row.invalid=true;return;}
            row.title=get(r,"text");
            if(row.title.isBlank()){row.invalid=true;return;}
            Key k=new Key(row.list,row.title);
            if(rows.putIfAbsent(k,row)!=null)duplicate.add(k);
        }else if(id.equals("android:id/summary"))row.summary=get(r,"text");
        else if(get(r,"checkable").equals("true"))row.checked+=id+"="+get(r,"checked")+"/";
    }
    private static boolean compatible(Row a,Row b){
        if(a==null || b==null || a.invalid || b.invalid || !a.summary.equals(b.summary) ||
                !a.checked.equals(b.checked))return false;
        Box x=a.node.bounds,y=b.node.bounds;
        return x.left==y.left && x.right==y.right && a.list.viewport.contains(x) && a.list.viewport.contains(y);
    }
    Map<Node,Box> confirmed(PreferenceEvidence next,Set<String> unsafe,int min){
        Map<ListKey,Map<Integer,Integer>> shifts=new HashMap<>();
        Map<Key,Row> paired=new HashMap<>();
        for(var entry:rows.entrySet()){
            Key key=entry.getKey();
            Row a=entry.getValue(),b=next.rows.get(key);
            if(duplicate.contains(key)||next.duplicate.contains(key)||!compatible(a,b)||
                    unsafe.contains(b.node.id))continue;
            Box x=a.node.bounds,y=b.node.bounds,v=key.list.viewport;
            if(y.top<=v.top || y.bottom>=v.bottom || y.height()<min || y.width()<min)continue;
            if(x.height()<min){paired.put(key,b);continue;}
            if(x.top>v.top && x.bottom<v.bottom && x.height()==y.height())
                shifts.computeIfAbsent(key.list,k->new HashMap<>()).merge(y.top-x.top,1,Integer::sum);
        }
        Map<Node,Box> proofs=new IdentityHashMap<>();
        for(var entry:paired.entrySet()){
            Key k=entry.getKey();
            Map<Integer,Integer> votes=shifts.get(k.list);
            if(votes==null || votes.size()!=1)continue;
            var vote=votes.entrySet().iterator().next();
            if(vote.getKey()==0 || vote.getValue()<2)continue;
            int delta=vote.getKey();
            Node first=rows.get(k).node;
            Box x=first.bounds,y=entry.getValue().node.bounds,v=k.list.viewport;
            if(Math.max(v.top,y.top-delta)==x.top && Math.min(v.bottom,y.bottom-delta)==x.bottom)
                proofs.put(first,y);
        }
        return proofs;
    }
}
