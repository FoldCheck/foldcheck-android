package com.foldcheck.cli;

import com.foldcheck.core.Geometry;
import com.foldcheck.core.Geometry.*;
import java.util.*;
import javax.xml.stream.XMLStreamReader;

/** Optional second viewport of a static ScrollView. Never infer a fix from one cropped box. */
final class ScrollEvidence {
    record Revealed(String id,Box partial,Box full) {}
    private record Parent(boolean horizontal,Box bounds,String id) {}
    private record State(String type,String label,String description,String checked) {}
    private record Target(Parent parent,State state,Node node) {}
    private final CardEvidence cards=new CardEvidence();
    private final PreferenceEvidence preferences=new PreferenceEvidence();
    private final Parent[] parents=new Parent[130];
    private final boolean[] unsupported=new boolean[130];
    private final Map<String,Target> targets=new HashMap<>();
    private final Set<String> seen=new HashSet<>(),duplicates=new HashSet<>();
    private static String get(XMLStreamReader r,String name){
        return Objects.toString(r.getAttributeValue(null,name),"");
    }
    void collect(XMLStreamReader r,int depth,Node node,boolean list,boolean editable,boolean compose) {
        cards.collect(r,depth,node,compose,editable);
        preferences.collect(r,depth,node,list,editable);
        String type=get(r,"class"),id=get(r,"resource-id");
        parents[depth]=parents[depth-1];
        unsupported[depth]=unsupported[depth-1];
        if(!id.isBlank() && !seen.add(id))duplicates.add(id);
        boolean scroll="true".equals(get(r,"scrollable"));
        if(scroll || list){
            boolean h=type.equals("android.widget.HorizontalScrollView");
            if(!scroll || parents[depth]!=null || !(h || type.equals("android.widget.ScrollView")))unsupported[depth]=true;
            else parents[depth]=new Parent(h,node.bounds,id);
            return;
        }
        if(unsupported[depth] || parents[depth]==null || id.isBlank() || !node.interactive ||
                editable || "true".equals(get(r,"password")))return;
        State state=new State(type,get(r,"text"),get(r,"content-desc"),get(r,"checked"));
        targets.put(id,new Target(parents[depth],state,node));
    }
    private boolean confirmed(Node cropped,ScrollEvidence later,Set<String> unsafe,int min) {
        String id=cropped.id;
        Target a=targets.get(id),b=later.targets.get(id);
        if(a==null || b==null || a.node!=cropped || duplicates.contains(id) || later.duplicates.contains(id)
                || !a.parent.equals(b.parent) || !a.state.equals(b.state) || unsafe.contains(id))return false;
        Box first=cropped.bounds,full=b.node.bounds,p=a.parent.bounds;
        if(!p.contains(first) || !p.contains(full) || full.width()<min || full.height()<min)return false;
        if(a.parent.horizontal)
            return first.top==full.top && first.bottom==full.bottom && first.width()<min &&
                    (first.left==p.left || first.right==p.right) && full.left>p.left && full.right<p.right;
        return first.left==full.left && first.right==full.right && first.height()<min &&
                (first.top==p.top || first.bottom==p.bottom) && full.top>p.top && full.bottom<p.bottom;
    }
    void apply(Scan.Report report,Scan later) {
        Set<String> unsafe=new HashSet<>();
        for(Issue issue:Geometry.inspect(report.safe,report.density,report.folds,later.nodes)){
            unsafe.add(issue.node.id);
            if(issue.other!=null)unsafe.add(issue.other.id);
        }
        if(report.navigationBar!=null)for(Node n:later.nodes)
            if(n.interactive && report.navigationBar.intersects(n.bounds))unsafe.add(n.id);
        int min=Geometry.minTarget(report.density);
        var proofs=preferences.confirmed(later.scroll.preferences,unsafe,min);
        proofs.putAll(cards.confirmed(later.scroll.cards,unsafe,min));
        var revealed=new ArrayList<Revealed>();
        report.issues.removeIf(issue->{
            if(!"SMALL_TARGET".equals(issue.code))return false;
            String id=issue.node.id;
            Box full=proofs.get(issue.node);
            if(full==null){
                if(!confirmed(issue.node,later.scroll,unsafe,min))return false;
                full=later.scroll.targets.get(id).node.bounds;
            }
            revealed.add(new Revealed(id,issue.node.bounds,full));
            return true;
        });
        if(!revealed.isEmpty())report.revealedTargets=revealed;
        if(report.issues.stream().noneMatch(i->i.code.equals("SMALL_TARGET")))report.fixes.remove("SMALL_TARGET");
        report.status=report.status();
    }
}
