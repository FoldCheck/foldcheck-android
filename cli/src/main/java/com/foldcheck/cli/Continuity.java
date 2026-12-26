package com.foldcheck.cli;

import com.foldcheck.core.Geometry.*;
import java.util.*;
import javax.xml.stream.XMLStreamReader;

/**
 * Opt-in, same-screen comparisons. Only exact non-empty identifiers are matched.
 * The index is local to a scan. It never serializes row titles, captions or values.
 */
final class Continuity {
    private record Key(String row,String role,String id) {}
    private static final class Frame {
        final String path;
        final boolean scroller;
        Frame row,control;
        boolean formContainer,directFormField;
        String title="";
        Frame(String path,boolean scroller){
            this.path=path;
            this.scroller=scroller;
        }
    }
    private record Field(Frame frame,Node node,String role,String id,String value) {
        Key key(){
            return new Key(frame.row==null?"":frame.row.title,role,id.isBlank()?frame.title:id);
        }
    }
    private final Frame[] frames=new Frame[130];
    private final List<Field> fields=new ArrayList<>();
    private final Map<Key,Field> keyed=new LinkedHashMap<>();
    private final Set<Key> duplicates=new HashSet<>();
    private final Map<String,Integer> titles=new HashMap<>();
    private int skipped;
    private boolean hasFormViewport;
    static final class Summary {
        int compared, rowsCompared, disappeared, rowsOffscreen, uncertain, changed;
    }
    private static String attr(XMLStreamReader r,String key) {
        return Objects.toString(r.getAttributeValue(null,key),"");
    }

    void collect(XMLStreamReader r,int depth,Node node,boolean list,boolean editable) {
        Frame parent=frames[depth-1];
        if(parent!=null && !node.path.substring(0,node.path.lastIndexOf('/')).equals(parent.path)) parent=null;
        Frame cur=frames[depth]=new Frame(node.path,list || attr(r,"scrollable").equals("true"));
        String type=attr(r,"class");
        cur.formContainer=type.equals("android.widget.ScrollView") ||
                type.equals("androidx.core.widget.NestedScrollView");
        if(cur.formContainer)hasFormViewport=true;
        if(parent!=null) {
            // ScrollView can be a form even with scrollable=false. A field
            // directly beneath it has its own label, not a separate row title.
            // Keep any outer row scope. Recycled or wrapped items remain rows.
            cur.directFormField=parent.formContainer && (editable || "true".equals(attr(r,"checkable")));
            cur.row=parent.scroller && !cur.directFormField?cur:parent.row;
            cur.control=parent.control;
        }
        boolean check="true".equals(attr(r,"checkable"));
        if("true".equals(attr(r,"password"))){
            skipped++;
            cur.control=null;
            return;
        }
        String text=attr(r,"text").trim();
        if(editable || check){
            cur.control=cur;
            String value=attr(r,editable?"text":"checked");
            if((editable && r.getAttributeValue(null,"text")==null) ||
                    (!editable && !value.equals("true") && !value.equals("false"))) {skipped++;return;}
            String id=attr(r,"resource-id").trim();
            if(id.isEmpty()){
                String desc=attr(r,"content-desc").trim();
                String hint=attr(r,"hint").trim();
                if(!desc.isEmpty()) id="desc:"+desc;
                else if(editable && !hint.isEmpty()) id="hint:"+hint;
                else if(!editable && !text.isEmpty()) cur.title=text;
            }else id="id:"+id;
            fields.add(new Field(cur,node,editable?"field":"toggle",id,value));
        }else if(!text.isEmpty() && attr(r,"class").endsWith("TextView")){
            if(cur.control!=null && cur.control.title.isEmpty())cur.control.title=text;
            else if(cur.control==null && cur.row!=null && cur.row.title.isEmpty()){
                cur.row.title=text;
                titles.merge(text,1,Integer::sum);
            }
        }
    }

    private void index(){
        for(Field f:fields){
            Key k=f.key();
            if(f.frame.row!=null && (k.row.isBlank() || titles.getOrDefault(k.row,0)!=1)){
                skipped++;
                continue;
            }
            // A single unlabelled toggle in a named row can be identified by that row.
            if(k.id.isBlank() && (k.row.isBlank() || !k.role.equals("toggle"))){skipped++;continue;}
            if(keyed.putIfAbsent(k,f)!=null)duplicates.add(k);
        }
    }
    void compare(Continuity before,Scan.Report report){
        before.index();
        index();
        Summary s=report.continuity=new Summary();
        Set<String> alreadyReported=new HashSet<>();
        for(Issue issue:report.issues)
            if(issue.code.equals("STATE_CHANGED"))alreadyReported.add(issue.node.path);
        s.uncertain=before.skipped+skipped;
        if(before.fields.isEmpty() && before.skipped==0)
            report.unknown.add("没有可比较的输入或勾选状态");
        for(var entry:before.keyed.entrySet()){
            Key k=entry.getKey();
            Field prior=entry.getValue(),now=keyed.get(k);
            if(before.duplicates.contains(k)||duplicates.contains(k)){
                s.uncertain++;
            }else if(now==null){
                if(!k.row.isEmpty() && !titles.containsKey(k.row)) s.rowsOffscreen++;
                else if(k.row.isEmpty() && k.role.equals("field") && skipped==0 &&
                        !prior.frame.directFormField && !hasFormViewport) s.disappeared++;
                else s.uncertain++;
            }else{
                s.compared++;
                if(!k.row.isEmpty())s.rowsCompared++;
                if(!prior.value.equals(now.value)){
                    s.changed++;
                    if(alreadyReported.add(now.node.path))report.issues.add(new Issue("STATE_CHANGED",now.node,null,null));
                    report.fixes.put("STATE_CHANGED","重建时恢复输入、筛选和勾选。列表按稳定的行标识恢复，避免按显示顺序写回。");
                }
            }
        }
        if(s.rowsOffscreen>0 && s.rowsCompared==0)
            report.unknown.add("未找到共同可见的列表项，请核对滚动位置与筛选条件");
        if(s.uncertain>0)report.unknown.add("有敏感字段、状态缺失或标识不唯一，无法核对的记录数 "+s.uncertain);
        if(s.disappeared>0){
            report.issues.add(new Issue("FIELDS_GONE",new Node("fields:"+s.disappeared,"",null,false),null,null));
            report.fixes.put("FIELDS_GONE","原输入框不再可见。检查表单是否收起、弹窗是否关闭或标签是否变化，重新打开核对草稿。");
        }
        report.status=report.status();
    }
}
