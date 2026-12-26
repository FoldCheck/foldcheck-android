package com.foldcheck.cli;

import com.foldcheck.core.Geometry.*;
import javax.xml.stream.XMLStreamReader;
import java.util.*;

/** An opt-in second capture of an unchanged vertical Compose list. Text stays local. */
final class CardEvidence {
    private record Label(String text,String description) {}
    private static final class Card {
        final Node node;
        final List<Label> labels=new ArrayList<>();
        boolean invalid;
        Card(Node n){node=n;}
    }
    private static final class Column {
        List<Card> cards=new ArrayList<>();
        boolean invalid;
        Map<List<Label>,Card> unique(Box viewport,int min){
            var index=new HashMap<List<Label>,Card>();
            for(var card:cards)if(whole(viewport,card,min)){
                if(index.containsKey(card.labels))index.put(card.labels,null);
                else index.put(card.labels,card);
            }
            return index;
        }
    }
    private final Map<Box,Column> columns=new HashMap<>();
    private final Column[] column=new Column[130];
    private final Card[] cards=new Card[130];
    private static String attr(XMLStreamReader r,String name){return Objects.toString(r.getAttributeValue(null,name),"");}
    void collect(XMLStreamReader r,int depth,Node node,boolean compose,boolean editable){
        column[depth]=null;
        cards[depth]=null;
        if(!compose)return;
        String type=attr(r,"class");
        boolean container="true".equals(attr(r,"scrollable"));
        Card card=cards[depth-1];
        if(container){
            if(card!=null){card.invalid=true;return;}
            if(type.equals("android.view.View") && !node.interactive){
                Column value=new Column();
                if(columns.putIfAbsent(node.bounds,value)!=null)columns.get(node.bounds).invalid=true;
                else column[depth]=value;
            }
            return;
        }
        Column parent=column[depth-1];
        if(parent!=null && type.equals("android.view.View") && node.interactive && attr(r,"resource-id").isEmpty()){
            card=new Card(node);
            parent.cards.add(card);
        }else if(card!=null && node.interactive)card.invalid=true;
        if(card==null)return;
        cards[depth]=card;
        if(editable || "true".equals(attr(r,"password")) || "true".equals(attr(r,"checkable"))){
            card.invalid=true;return;
        }
        String text=attr(r,"text"),desc=attr(r,"content-desc");
        if(!text.isBlank() || !desc.isBlank())card.labels.add(new Label(text,desc));
    }
    private static boolean whole(Box v,Card card,int min){
        if(card==null || card.invalid || card.labels.isEmpty())return false;
        Box b=card.node.bounds;
        return v.contains(b) && b.top>v.top && b.bottom<v.bottom && b.height()>=min && b.width()>=min;
    }
    private static boolean aligned(Box a,Box b){return a.left==b.left && a.right==b.right;}
    // In a short pane a downward swipe can leave only one full row in common.
    // An independently identifiable bottom card must move the same distance.
    private static boolean bottomWitness(Column a,Column b,Box v,int delta,int min){
        if(delta<=0 || a.cards.size()<3 || b.cards.size()<3)return false;
        Card bottom=a.cards.get(a.cards.size()-1),edge=b.cards.get(b.cards.size()-1);
        if(!whole(v,bottom,min) || edge.invalid || edge.labels.isEmpty())return false;
        Box x=bottom.node.bounds,y=edge.node.bounds;
        if(!v.contains(y) || y.bottom!=v.bottom || y.height()>=min || !aligned(x,y)
                || (long)x.top+delta!=y.top || (long)x.bottom+delta<=y.bottom)return false;
        int size=edge.labels.size();
        if(bottom.labels.size()<size || !bottom.labels.subList(0,size).equals(edge.labels))return false;
        for(Column c:List.of(a,b))for(Card other:c.cards){
            if(other==bottom || other==edge)continue;
            if(other.invalid || other.node.bounds.bottom>(c==a?x.top:y.top))return false;
            if(other.labels.size()>=size && other.labels.subList(0,size).equals(edge.labels))return false;
        }
        return true;
    }
    Map<Node,Box> confirmed(CardEvidence next,Set<String> unsafe,int min){
        Map<Node,Box> proof=new IdentityHashMap<>();
        for(var entry:columns.entrySet()){
            Box v=entry.getKey();
            Column a=entry.getValue(),b=next.columns.get(v);
            if(a.invalid || b==null || b.invalid)continue;
            var first=a.unique(v,min);
            var last=b.unique(v,min);
            int anchors=0,delta=0;
            for(var pair:first.entrySet()){
                Card one=pair.getValue(),two=last.get(pair.getKey());
                if(one==null || two==null)continue;
                Box x=one.node.bounds,y=two.node.bounds;
                int dy=y.top-x.top;
                if(!aligned(x,y) || x.height()!=y.height() || dy==0 || (anchors>0 && dy!=delta)){
                    anchors=0;break;
                }
                delta=dy;anchors++;
            }
            if(anchors==0 || a.cards.isEmpty())continue;
            boolean upper=delta>0;
            Card clipped=a.cards.get(upper?0:a.cards.size()-1);
            Box x=clipped.node.bounds;
            if(clipped.invalid || clipped.labels.isEmpty() || x.height()>=min || (upper?x.top!=v.top:x.bottom!=v.bottom) || !v.contains(x))continue;
            // A partial edge label by itself may be repeated. Require additional motion evidence in that case.
            int possible=0;
            Box full=null;
            for(Card later:b.cards){
                if(!whole(v,later,min) || later.labels.size()<clipped.labels.size())continue;
                int start=upper?later.labels.size()-clipped.labels.size():0;
                if(!later.labels.subList(start,start+clipped.labels.size()).equals(clipped.labels))continue;
                possible++;
                Box y=later.node.bounds;
                boolean exposed=upper ? (long)x.bottom+delta==y.bottom && (long)y.top-delta<v.top
                                      : (long)x.top+delta==y.top && (long)y.bottom-delta>v.bottom;
                if(aligned(x,y) && exposed &&
                    last.get(later.labels)==later && !unsafe.contains(later.node.id))full=y;
            }
            if(full!=null && (possible==1 || anchors>=2 || bottomWitness(a,b,v,delta,min)))proof.put(clipped.node,full);
        }
        return proof;
    }
}
