package com.foldcheck.cli;

import com.foldcheck.core.Geometry.*;
import java.awt.image.BufferedImage;
import java.io.*;
import javax.imageio.*;
import javax.imageio.stream.MemoryCacheImageInputStream;

/** Optional local check for a short word split over multiple baselines. No OCR or file cache. */
final class Visual {
    private Visual() {}
    private static BufferedImage read(byte[] bytes,Box window) throws IOException {
        ImageReader reader=ImageIO.getImageReadersByFormatName("PNG").next();
        try (MemoryCacheImageInputStream in=new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            reader.setInput(in,true,true);
            int w=reader.getWidth(0), h=reader.getHeight(0);
            if (w<window.right || h<window.bottom || (long)w*h>16_000_000L || w>8192 || h>8192)
                throw new IOException("PNG dimensions do not match screen bounds");
            return reader.read(0);
        } finally { reader.dispose(); }
    }

    static void inspect(Scan scan, Scan.Report report, byte[] png) throws IOException {
        if(scan.labels.isEmpty() && scan.plainLabels==null)return;
        BufferedImage image=read(png,scan.window);
        if(scan.plainLabels!=null)FoldInk.attach(scan,report,image);
        long budget=2L*image.getWidth()*image.getHeight();
        for (Node node:scan.labels) {
            Box bounds=node.bounds;
            budget-=bounds.area();
            int lines=budget<0?0:rows(image,bounds,report.density);
            if (lines==0) { report.visualUnknown++; continue; }
            report.visualChecked++;
            if (lines>1) {
                report.issues.add(new Issue("LABEL_WRAPPED",node,null,null));
                report.fixes.put("LABEL_WRAPPED","短按钮文字疑似被折成多行，请核对截图并优先留足宽度或调整字号");
            }
        }
        if (report.visualUnknown>0) report.unknown.add("截图中有短按钮标签无法可靠分辨");
        report.status=report.status();
    }

    private static int luminance(int rgb) {
        return (54*((rgb>>16)&255)+183*((rgb>>8)&255)+19*(rgb&255))>>8;
    }

    // Dominant local fill + horizontal projection. A dot over an i, a border
    // and image noise must not be mistaken for a second row of letters.
    static int rows(BufferedImage image,Box b,float density) {
        if (b.left<0 || b.top<0 || b.right>image.getWidth() || b.bottom>image.getHeight()) return 0;
        int inset=Math.max(1,Math.min(b.width(),b.height())/25);
        int w=b.width()-2*inset,h=b.height()-2*inset;
        if(w<8 || h<8) return 0;
        int[] histogram=new int[64];
        int[] row=new int[w];
        int mode=0;
        for (int y=b.top+inset;y<b.bottom-inset;y++) {
            image.getRGB(b.left+inset,y,w,1,row,0,w);
            for(int pixel:row) {
                if((pixel>>>24)<240) return 0;
                int bin=luminance(pixel)>>2;
                if(++histogram[bin]>histogram[mode]) mode=bin;
            }
        }
        if(histogram[mode]<w*h*.50) return 0;
        int bg=mode*4+2, minInk=Math.max(2,w/50);
        int minHeight=Math.max(4,Math.round(5*density));
        int minGap=Math.max(2,Math.round(1.5f*density));
        int start=-1,last=-1,max=0,second=0;
        for(int y=0;y<=h;y++) {
            int ink=0;
            if(y<h) {
                image.getRGB(b.left+inset,b.top+inset+y,w,1,row,0,w);
                for (int pixel:row) if(Math.abs(luminance(pixel)-bg)>55) ink++;
            }
            if (ink>=minInk && ink<w*.92) {
                if(start<0) start=y;
                last=y;
            } else if (start>=0 && (y==h || y-last>=minGap)) {
                int height=last-start+1;
                if(height>max) { second=max; max=height; }
                else second=Math.max(second,height);
                start=-1;
            }
        }
        if(max<minHeight) return 0;
        return second>=minHeight && second>=max*.55 ? 2 : 1;
    }
}
