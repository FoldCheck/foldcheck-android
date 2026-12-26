package com.foldcheck.cli;

import com.foldcheck.core.Geometry.*;
import java.util.*;
import javax.xml.stream.XMLStreamReader;

/** Three captures of one unchanged, vertical list. Labels stay in memory only. */
final class ListPosition {
    record Summary(String result,int tracked,int visible) {}
    private static final class Row {
        final Box bounds;
        final List<String> texts=new ArrayList<>(),descriptions=new ArrayList<>();
        boolean invalid;
        Row(Box b){bounds=b;}
        List<String> key(){return texts.isEmpty()?descriptions:texts;}
    }
    private static final class Column {
        final Box bounds;
        final List<Row> rows=new ArrayList<>();
        Column(Box b){bounds=b;}
    }
    private record View(List<List<String>> ordered,Set<List<String>> visible,List<List<String>> inner) {}
    private final List<Column> lists=new ArrayList<>();
    private final Column[] containers=new Column[130];
    private final Row[] ancestors=new Row[130];
    private final boolean[] blocked=new boolean[130];
    private static boolean flag(XMLStreamReader r,String name){return "true".equals(r.getAttributeValue(null,name));}

    void enter(XMLStreamReader r,int d,boolean inApp){
        containers[d]=null;
        ancestors[d]=ancestors[d-1];
        blocked[d]=!inApp || blocked[d-1] || flag(r,"password") || flag(r,"editable")
                || Objects.toString(r.getAttributeValue(null,"class"),"").endsWith("EditText");
        if(blocked[d] && ancestors[d]!=null)ancestors[d].invalid=true;
    }
    void collect(XMLStreamReader r,int d,Box bounds,String type,boolean tap,String text){
        if(blocked[d])return;
        if(flag(r,"scrollable")){
            if(ancestors[d]!=null){ancestors[d].invalid=true;return;}
            if(type.equals("android.view.View") || type.endsWith("RecyclerView") || type.endsWith("ListView")){
                containers[d]=new Column(bounds);
                lists.add(containers[d]);
            }
            return;
        }
        Row row=ancestors[d];
        if(containers[d-1]!=null && (tap || flag(r,"selected"))){
            row=new Row(bounds);
            containers[d-1].rows.add(row);
            ancestors[d]=row;
        }else if(row!=null && tap)row.invalid=true;
        if(row==null || row.invalid)return;
        String desc=Objects.toString(r.getAttributeValue(null,"content-desc"),"");
        if(!text.isBlank())row.texts.add("t"+text);
        if(!desc.isBlank())row.descriptions.add("d"+desc);
    }

    private View single(){
        Column list=null;
        for(var col:lists)if(col.rows.size()>=2){
            if(list!=null)return null;
            list=col;
        }
        if(list==null)return null;
        var order=new ArrayList<List<String>>();
        var visible=new HashSet<List<String>>();
        var inner=new ArrayList<List<String>>();
        int bottom=Integer.MIN_VALUE;
        for(var row:list.rows){
            Box b=row.bounds;
            if(row.invalid || b.top<bottom || !list.bounds.intersects(b))return null;
            bottom=b.bottom;
            var key=row.key();
            boolean full=b.top>list.bounds.top && b.bottom<list.bounds.bottom;
            if(key.isEmpty() && full)return null;
            if(!key.isEmpty() && !visible.add(key))return null;
            order.add(key);
            if(full)inner.add(key);
        }
        if(visible.size()<2 || inner.isEmpty())return null;
        return new View(order,visible,inner);
    }
    private static boolean startsWith(View view,List<List<String>> prefix){
        return view.ordered.subList(0,2).equals(prefix);
    }
    private static boolean sameEnd(View a,View b){
        int i=a.ordered.size()-1,j=b.ordered.size()-1;
        if(a.ordered.get(i).isEmpty() || a.ordered.get(i-1).isEmpty())return false;
        return a.ordered.get(i).equals(b.ordered.get(j)) && a.ordered.get(i-1).equals(b.ordered.get(j-1));
    }
    void compare(ListPosition initial,ListPosition previous,Scan.Report r){
        var top=initial.single();
        var prior=previous.single();
        var now=single();
        int tracked=0,visible=0;
        String result="UNKNOWN";
        if(top!=null && prior!=null && now!=null && !top.ordered.get(0).isEmpty() && !top.ordered.get(1).isEmpty()){
            var prefix=top.ordered.subList(0,2);
            tracked=prior.inner.size();
            for(var key:prior.inner)if(now.visible.contains(key))visible++;
            boolean leftStart=Collections.disjoint(prior.visible,prefix);
            if(leftStart && startsWith(now,prefix) && visible<tracked){
                result="RESET";
                r.issues.add(new Issue("LIST_RESET",new Node("list","",null,false),null,null));
                r.fixes.put("LIST_RESET","原先可见的列表条目移出画面，列表又从首批条目开始。请在单栏和双栏之外共用阅读位置，按稳定条目编号恢复，切换分类时重置。");
            }else if(now.visible.contains(prior.inner.get(0)) || (startsWith(prior,prefix) && startsWith(now,prefix))){
                result="VISIBLE";
            }else if(visible>0 && sameEnd(prior,now)){
                result="END_VISIBLE";
            }
        }
        if(result.equals("UNKNOWN"))
            r.unknown.add("未能确认列表位置。需同一分类的首屏参照、切换前后可辨认的单列条目和未变化的数据");
        r.position=new Summary(result,tracked,visible);
        r.status=r.status();
    }
}
