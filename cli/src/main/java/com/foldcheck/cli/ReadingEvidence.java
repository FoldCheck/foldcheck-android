package com.foldcheck.cli;

import com.foldcheck.core.Geometry.*;
import java.util.*;
import javax.xml.stream.XMLStreamReader;

/** Ephemeral text, never copied to the public report. One pass over visible nodes. */
final class ReadingEvidence {
    record Point(int x,int y) {
        static Point parse(String v){
            if(!v.matches("[0-9]{1,7},[0-9]{1,7}"))throw new IllegalArgumentException("需要切换前标题的像素坐标 x,y");
            String[] a=v.split(",");
            return new Point(Integer.parseInt(a[0]),Integer.parseInt(a[1]));
        }
        boolean in(Box b){return x>=b.left && x<b.right && y>=b.top && y<b.bottom;}
    }
    record Summary(String mode,String result,int markers,int retained) {}
    private static final class Entry {
        int rows,readers;
        String row;
        Box bounds;
    }
    // Only the explicit restart comparison needs a semantic page signature.
    // Do not include these labels or any raw application text in Summary.
    private record Part(String role,String id,String text,String description,boolean inAction,
                        boolean action,boolean enabled,boolean checkable,boolean selected,boolean checked) {}
    private final List<Part> signature;
    private boolean unsafe;
    ReadingEvidence(boolean restore){signature=restore?new ArrayList<>():null;}
    private final Map<String,Entry> labels=new HashMap<>();
    private final String[] actions=new String[130];
    private final boolean[] excluded=new boolean[130];
    private static boolean flag(XMLStreamReader r,String key){
        return "true".equals(r.getAttributeValue(null,key));
    }
    void enter(XMLStreamReader r,int depth,String path,boolean target){
        actions[depth]=actions[depth-1];
        String type=Objects.toString(r.getAttributeValue(null,"class"),"");
        excluded[depth]=!target || excluded[depth-1] || flag(r,"password") || flag(r,"editable")
                || type.endsWith("EditText") || type.endsWith("WebView");
        boolean action=flag(r,"clickable") || flag(r,"long-clickable");
        boolean selected=flag(r,"selected"),checkable=flag(r,"checkable");
        if(actions[depth]==null && !flag(r,"scrollable") && (action || checkable || selected))actions[depth]=path;
        if(signature==null || !target)return;
        if(excluded[depth]){unsafe=true;return;}
        String text=Objects.toString(r.getAttributeValue(null,"text"),"");
        String desc=Objects.toString(r.getAttributeValue(null,"content-desc"),"");
        boolean checked=flag(r,"checked");
        if(!text.isBlank() || !desc.isBlank() || selected || checked || checkable || action)
            signature.add(new Part(type,Objects.toString(r.getAttributeValue(null,"resource-id"),""),
                    text,desc,actions[depth]!=null,action,!"false".equals(r.getAttributeValue(null,"enabled")),
                    checkable,selected,checked));
    }
    void collect(int depth,String type,String text,Box bounds){
        if(excluded[depth] || !type.endsWith("TextView") || text.isBlank() || text.length()>4096)return;
        Entry entry=labels.computeIfAbsent(text,k->new Entry());
        if(actions[depth]==null){entry.readers++; entry.bounds=bounds;}
        else {entry.rows++; entry.row=actions[depth];}
    }
    private List<String> anchors(Point point){
        if(point!=null){
            var picks=new ArrayList<String>();
            for(var pair:labels.entrySet()){
                Entry e=pair.getValue();
                if(e.readers==1 && point.in(e.bounds))picks.add(pair.getKey());
            }
            return picks.size()==1?picks:List.of();
        }
        // Two distinct unambiguous labels must tie one action to the open reader.
        Map<String,List<String>> groups=new HashMap<>();
        labels.forEach((text,e)->{
            if(e.readers==1 && e.rows==1)groups.computeIfAbsent(e.row,k->new ArrayList<>()).add(text);
        });
        List<String> choice=List.of();
        for(var group:groups.values())if(group.size()>=2){
            if(!choice.isEmpty())return List.of();
            choice=group;
        }
        return choice;
    }
    private boolean switchedFrom(ReadingEvidence previous){
        List<String> now=anchors(null);
        if(now.isEmpty())return false;
        String row=null;
        for(String key:now){
            Entry e=previous.labels.get(key);
            if(e==null || e.readers!=0 || e.rows!=1 || row!=null && !row.equals(e.row))return false;
            row=e.row;
        }
        return true;
    }
    void restore(ReadingEvidence previous, ReadingEvidence initial, Point point, boolean compatible, Scan.Report r){
        var keys=previous.anchors(point);
        String result="UNKNOWN";
        String hint="无法核实恢复结果。请选取切换前独有的正文或展开内容，并提供目标窗口内未操作的初始页面";
        if(compatible && !unsafe && !previous.unsafe && !initial.unsafe && keys.size()==1 && initial.labels.size()>=2){
            String key=keys.get(0);
            Entry base=initial.labels.get(key), now=labels.get(key);
            if((base==null || (base.readers==0 && base.rows==1)) && (now==null || now.rows<=1)){
                if(now!=null && now.readers==1){
                    result="RETAINED";
                }else if((now==null || now.readers==0) && signature.equals(initial.signature)){
                    result="DEFAULT_PAGE";
                    r.issues.add(new Issue("STATE_RESET",new Node("state","",null,false),null,null));
                    r.fixes.put("STATE_RESET","原来打开的内容已经消失，当前画面与初始页一致。保存分类、条目编号和详情或展开状态，重新创建页面时按编号恢复，随后验证返回操作。");
                }else{
                    hint="原内容无法唯一确认，当前画面与初始页也不完全一致。请检查分类、加载状态和可见区域";
                }
            }
        }
        if(result.equals("UNKNOWN"))r.unknown.add(hint);
        r.detail=new Summary("RESTORE",result,keys.size(),result.equals("RETAINED")?1:0);
        r.status=r.status();
    }
    void compare(ReadingEvidence previous,Point point,Scan.Report r){
        List<String> keys=previous.anchors(point);
        int matches=0;
        Set<String> rows=new HashSet<>();
        boolean ambiguous=false;
        for(String key:keys){
            Entry e=labels.get(key);
            if(e==null)continue;
            if(e.readers==1)matches++;
            if(e.readers>1 || e.rows>1)ambiguous=true;
            if(e.rows==1)rows.add(e.row);
        }
        String result;
        if(!keys.isEmpty() && !ambiguous && matches==keys.size()){
            result="RETAINED";
        }else if(!keys.isEmpty() && !ambiguous && matches==0 && switchedFrom(previous)){
            result="SWITCHED";
            r.issues.add(new Issue("DETAIL_SWITCHED",new Node("detail","",null,false),null,null));
            r.fixes.put("DETAIL_SWITCHED","详情跳到原列表里的另一项。按稳定编号恢复当前选择，避免窗口变化时重新选中首项。");
        }else if(!ambiguous && matches==0 && rows.size()==1){
            result="LIST_ONLY";
            r.issues.add(new Issue("DETAIL_GONE",new Node("detail","",null,false),null,null));
            r.fixes.put("DETAIL_GONE","原先阅读的内容只在可点选的条目中找到。保存选中项及详情页状态，切换到单栏时恢复详情，返回时再显示列表。");
        }else{
            result="UNKNOWN";
            r.unknown.add(keys.isEmpty()?"无法唯一定位原详情，请用 --detail-at 指定原画面中独立标题的位置":
                "详情内容不唯一、不可见或仅部分匹配，请核对切换前后画面");
        }
        r.detail=new Summary(point==null?"AUTO":"POINT",result,keys.size(),matches);
        r.status=r.status();
    }
}
