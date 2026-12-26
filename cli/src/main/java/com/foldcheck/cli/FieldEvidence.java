package com.foldcheck.cli;

import com.foldcheck.core.Geometry.*;
import java.util.*;

/** Observed input/label rectangles only. No strings from the editor or its captions. */
final class FieldEvidence {
    private record Group(String parent,int width) {}
    private static final class Field {
        final Node input;
        final Group group;
        Node caption;
        boolean picker,ambiguous;
        Field(Node input,String parent){
            this.input=input;
            group=new Group(parent,input.bounds.width());
        }
    }
    private static final class Peers {
        int count,shortest=Integer.MAX_VALUE;
        void add(int h){count++;shortest=Math.min(shortest,h);}
    }
    private final Map<String,Field> fields=new LinkedHashMap<>();
    private static String parent(String path){return path.substring(0,path.lastIndexOf('/'));}
    void collect(Node n,boolean editor,String type,boolean labelled){
        if(editor){
            fields.put(n.path,new Field(n,parent(n.path)));
        }else if(type.endsWith(".Spinner"))picker(n.path);
        else if(labelled && type.endsWith(".TextView") && !n.interactive){
            Field field=fields.get(parent(n.path));
            if(field==null || !field.input.bounds.intersects(n.bounds))return;
            if(field.caption!=null)field.ambiguous=true;
            else field.caption=n;
        }
    }
    void picker(String path){
        Field field=fields.get(parent(path));
        if(field!=null)field.picker=true;
    }
    void inspect(Scan.Report r){
        Map<Group,Peers> groups=new HashMap<>();
        int measured=0;
        for(Field f:fields.values()){
            if(f.caption==null || f.ambiguous)continue;
            measured++;
            if(f.caption.bounds.height()>=12*r.density && f.input.bounds.height()>=60*r.density)
                groups.computeIfAbsent(f.group,k->new Peers()).add(f.input.bounds.height());
        }
        r.fieldsInspected=fields.size();
        r.fieldCaptions=measured;
        if(fields.isEmpty())r.unknown.add("未找到可检查的非密码输入框");
        for(Field f:fields.values()){
            // A narrow band of a text label may remain even on a full-size touch target.
            if(f.caption!=null && !f.ambiguous && f.caption.bounds.height()<8*r.density){
                r.issues.add(new Issue("FIELD_CAPTION_CLIPPED",f.caption,f.input,null));
                r.fixes.put("FIELD_CAPTION_CLIPPED","输入框内的文字标签可见高度不足 8 dp，请核对实际显示。为标签留出行高，必要时改为分列或滚动表单。");
            }else if(f.caption==null && f.picker){
                Peers peers=groups.get(f.group);
                if(peers!=null && peers.count>=2 && 4L*f.input.bounds.height()<=3L*peers.shortest){
                    r.issues.add(new Issue("FIELD_COMPRESSED",f.input,null,null));
                    r.fixes.put("FIELD_COMPRESSED","下拉框没有可见的内部标签，高度至多为同组等宽输入框的四分之三。检查当前值是否可读及菜单能否点开。");
                }
            }
        }
        r.status=r.status();
    }
}
