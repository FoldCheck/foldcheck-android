package com.foldcheck.cli;

import com.foldcheck.core.Geometry.*;
import java.awt.image.BufferedImage;
import java.util.*;

/** Optional screenshot evidence for static labels on near-uniform backgrounds.
 * Never dismiss an issue from pixels. Never shrink a touch target to the text inside it.
 */
final class FoldInk {
    private record Run(Box ink,int[] xs,int[] ys) {}
    record Result(String position,Box bounds) {}
    private static final Result UNKNOWN=new Result("UNKNOWN",null);
    private FoldInk(){}
    static void attach(Scan scan,Scan.Report report,BufferedImage img){
        long remaining=2L*img.getWidth()*img.getHeight();
        Map<String,Run> cache=new HashMap<>();
        Map<Integer,Result> result=new LinkedHashMap<>();
        int unknown=0;
        for(int i=0;i<report.issues.size();i++){
            Issue issue=report.issues.get(i);
            Node node=issue.node;
            if(issue.fold==null || node.interactive || !scan.plainLabels.contains(node.path))continue;
            Box b=node.bounds;
            if(!cache.containsKey(node.path)){
                remaining-=b.area();
                cache.put(node.path,remaining<0?null:measure(img,b));
            }
            Run run=cache.get(node.path);
            Result found=run==null?UNKNOWN:location(run,b,issue.fold);
            if(found==UNKNOWN)unknown++;
            result.put(i+1,found);
        }
        if(!result.isEmpty())report.ink=result;
        if(unknown>0)report.unknown.add("截图中有 "+unknown+" 个跨折叠区的静态标签无法分离前景");
        report.status=report.status();
    }
    private static Result location(Run run,Box b,Fold f) {
        int[] bins=f.vertical?run.xs:run.ys;
        int offset=f.vertical?b.left:b.top;
        int before=0,inside=0,after=0;
        for(int i=0;i<bins.length;i++){
            if(i+offset<f.start)before+=bins[i];
            else if(i+offset>=f.end)after+=bins[i];
            else inside+=bins[i];
        }
        if(inside>=3)return new Result("BAND",run.ink);
        if(before>=3 && after>=3)return new Result("BOTH_SIDES",run.ink);
        if(inside!=0 || (before>0 && after>0))return UNKNOWN;
        return new Result("ONE_SIDE",run.ink);
    }
    private static Run measure(BufferedImage img,Box b){
        int w=b.width(),h=b.height();
        if(b.left<0 || b.top<0 || b.right>img.getWidth() || b.bottom>img.getHeight() || w<8 || h<8)return null;
        int[] row=new int[w],colors=new int[4096];
        int mode=0;
        for(int y=b.top;y<b.bottom;y++){
            img.getRGB(b.left,y,w,1,row,0,w);
            for(int pixel:row){
                if((pixel>>>24)<250)return null;
                int index=((pixel>>>12)&0xf00)|((pixel>>>8)&0xf0)|((pixel>>>4)&15);
                if(++colors[index]>colors[mode])mode=index;
            }
        }
        if(colors[mode]<b.area()*.75)return null;
        int red=(mode>>8)*16+8, green=((mode>>4)&15)*16+8, blue=(mode&15)*16+8;
        int[] columns=new int[w],rows=new int[h];
        int l=w,t=h,r=-1,end=-1,ink=0,edge=0;
        for(int y=0;y<h;y++){
            img.getRGB(b.left,b.top+y,w,1,row,0,w);
            for(int x=0;x<w;x++){
                int pixel=row[x];
                int d=Math.max(Math.abs((pixel&255)-blue),Math.max(Math.abs(((pixel>>>8)&255)-green),
                        Math.abs(((pixel>>>16)&255)-red)));
                if(d<48)continue;
                if(x==0||x==w-1||y==0||y==h-1)edge++;
                rows[y]++;columns[x]++;ink++;
                l=Math.min(x,l);t=Math.min(y,t);r=Math.max(x,r);end=Math.max(y,end);
            }
        }
        if(ink<8 || r-l<1 || end-t<3 || edge>Math.max(2,(w+h)/50))return null;
        return new Run(new Box(b.left+l,b.top+t,b.left+r+1,b.top+end+1),columns,rows);
    }
}
