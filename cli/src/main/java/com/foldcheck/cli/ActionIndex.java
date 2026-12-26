package com.foldcheck.cli;

import com.foldcheck.core.Geometry.*;
import java.util.*;
import javax.xml.stream.XMLStreamReader;

/** Optional index of actions on the same screen. Strings used for matching stay in memory. */
final class ActionIndex {
    private static final class Target {
        final Node node;
        final String id;
        final boolean scroll;
        final Set<String> descriptions=new LinkedHashSet<>();
        String caption;
        Target(Node n,String key,boolean inScroll){node=n;id=key;scroll=inScroll;}
    }
    private final List<Target> actions=new ArrayList<>();
    private final Map<String,List<Target>> keys=new HashMap<>();
    private final Target[] owner=new Target[130];
    private final boolean[] scrolling=new boolean[130];
    private boolean scrollable;
    private void add(String key,Target target){
        keys.computeIfAbsent(key,k->new ArrayList<>()).add(target);
    }
    private static String get(XMLStreamReader r,String key){
        return Objects.toString(r.getAttributeValue(null,key),"").strip();
    }
    void collect(XMLStreamReader r,int depth,Node node,boolean list,boolean editable){
        owner[depth]=owner[depth-1];
        scrolling[depth]=scrolling[depth-1] || list || "true".equals(get(r,"scrollable"));
        scrollable|=scrolling[depth];
        String id=get(r,"resource-id");
        if(node!=null && !list && (node.interactive || !id.isEmpty() || "true".equals(get(r,"clickable")))){
            Target target=new Target(node,id,scrolling[depth]);
            if(!id.isEmpty())add("id:"+id,target);
            if(node.interactive){
                owner[depth]=target;
                actions.add(target);
            }
        }
        Target active=owner[depth];
        if(active==null || editable || get(r,"password").equals("true"))return;
        String desc=get(r,"content-desc"),caption=get(r,"text");
        if(!desc.isEmpty() && active.descriptions.add(desc))add("desc:"+desc,active);
        if(active.caption==null && !caption.isEmpty()){
            active.caption=caption;
            add("text:"+caption,active);
        }
    }
    private int count(String key){return keys.getOrDefault(key,List.of()).size();}
    private Target one(String key){return count(key)==1?keys.get(key).get(0):null;}

    void compare(ActionIndex before,Scan.Report r){
        int compared=0,unkeyed=0,inconclusive=0;
        Set<String> missing=new HashSet<>();
        for(Issue i:r.issues)if("MISSING".equals(i.code))missing.add(i.node.id);
        for(Target original:before.actions){
            boolean hasId=!original.id.isEmpty();
            if(!hasId && original.descriptions.isEmpty()){unkeyed++;continue;}
            String key=hasId?"id:"+original.id:"desc:"+original.descriptions.iterator().next();
            if(before.count(key)!=1 || count(key)>1){inconclusive++;continue;}
            Target match=one(key);
            if(match==null && hasId && original.descriptions.size()==1){
                // Some responsive layouts switch resource ids but retain the same
                // uniquely labelled action. Required-id checks stay strict.
                String desc="desc:"+original.descriptions.iterator().next();
                if(before.count(desc)==1){
                    if(count(desc)>1){inconclusive++;continue;}
                    match=one(desc);
                }
            }
            if(match==null && !hasId && original.caption!=null){
                String title="text:"+original.caption;
                if(before.count(title)==1)match=one(title);
            }
            if(match==null){
                // Only an absence can be explained by scrolling. A visible,
                // uniquely identified field can still be compared in a scroll view.
                if(scrollable || original.scroll){inconclusive++;continue;}
                if(hasId){
                    if(missing.add(original.id))r.issues.add(Scan.missing(original.id));
                    r.fixes.put("MISSING","复核当前页面、折叠菜单及滚动位置，检查原控件是否仍可操作");
                }else{
                    r.issues.add(new Issue("ACTION_NOT_FOUND",new Node(original.node.id,"",null,false),null,null));
                    r.fixes.put("ACTION_NOT_FOUND","未找到原有操作说明，请复核控件与无障碍标签是否随窗口丢失或改名");
                }
            }else if(!match.node.interactive){
                r.issues.add(new Issue("ACTION_DISABLED",match.node,null,null));
                r.fixes.put("ACTION_DISABLED","原控件已无法直接操作，请复核启用状态及点击处理");
            }else if(!match.descriptions.containsAll(original.descriptions)){
                if(match.scroll || original.scroll){inconclusive++;continue;}
                r.issues.add(new Issue("ACTION_LABEL_LOST",match.node,null,null));
                r.fixes.put("ACTION_LABEL_LOST","请核对图标与无障碍说明。若长标题挤掉图标，可在同一行给标题分配剩余宽度并允许换行");
            }
            compared++;
        }
        r.actionsCompared=compared;
        r.actionsWithoutKey=unkeyed;
        if(inconclusive>0)r.unknown.add("存在滚动区域或重复标识，无法判定的操作数 "+inconclusive);
        if(compared==0)r.unknown.add("未找到可唯一匹配的操作标识或无障碍说明");
        r.status=r.status();
    }
}
