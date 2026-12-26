package com.foldcheck.core;

import java.util.*;

/** Integer pixels in ONE coordinate space. Right and bottom edges are exclusive. */
public final class Geometry {
    private Geometry() {}

    public static final class Box {
        public final int left, top, right, bottom;
        public Box(int l, int t, int r, int b) {
            if (l >= r || t >= b || (long)r-l > Integer.MAX_VALUE || (long)b-t > Integer.MAX_VALUE)
                throw new IllegalArgumentException("Invalid rectangle: " + l+","+t+","+r+","+b);
            left=l; top=t; right=r; bottom=b;
        }
        public int width() { return right-left; }
        public int height() { return bottom-top; }
        public long area() { return (long)width()*height(); }
        public boolean contains(Box b) {
            return left<=b.left && top<=b.top && right>=b.right && bottom>=b.bottom;
        }
        public boolean intersects(Box b) {
            return left<b.right && right>b.left && top<b.bottom && bottom>b.top;
        }
        @Override public boolean equals(Object o) {
            if (!(o instanceof Box)) return false;
            Box b=(Box)o;
            return left==b.left && top==b.top && right==b.right && bottom==b.bottom;
        }
        @Override public int hashCode() { return Objects.hash(left,top,right,bottom); }
        @Override public String toString() { return "["+left+","+top+"]["+right+","+bottom+"]"; }
    }

    /** A full-span obstruction. A separating zero-width line still divides a window. */
    public static final class Fold {
        public final boolean vertical, active;
        public final int start, end;
        public Fold(boolean vertical, int start, int end, boolean active) {
            if (end<start) throw new IllegalArgumentException("Reversed fold");
            this.vertical=vertical; this.start=start; this.end=end; this.active=active;
        }
        public boolean crosses(Box b) {
            return active && (vertical ? b.left<end && b.right>start : b.top<end && b.bottom>start);
        }
    }

    public static final class Node {
        public final String id, path;
        public final Box bounds;
        public final boolean interactive;
        public Node(String id, String path, Box bounds, boolean interactive) {
            this.id=id; this.path=path; this.bounds=bounds; this.interactive=interactive;
        }
    }

    public static final class Issue {
        public final String code;
        public final Node node, other;
        public final Fold fold;
        public Issue(String code, Node node, Node other, Fold fold) {
            this.code=code; this.node=node; this.other=other; this.fold=fold;
        }
    }

    public static int minTarget(float density) {
        if (!(density>0 && density<=20)) throw new IllegalArgumentException("Invalid density");
        return Math.round(48*density);
    }
    private static boolean ancestor(String parent,String child) {
        return child.length()>parent.length() && child.startsWith(parent) && child.charAt(parent.length())=='/';
    }

    /** Sweep visible targets in reading order. A nested icon is not a sibling collision. */
    public static List<Issue> inspect(Box safe,float density,List<Fold> folds,List<Node> nodes) {
        int min=minTarget(density);
        List<Issue> issues=new ArrayList<>();
        List<Node> taps=new ArrayList<>();
        for (Node n : nodes) {
            Box b=n.bounds;
            if (!safe.intersects(b)) {
                issues.add(new Issue("OUTSIDE",n,null,null));
                continue;
            }
            if (!safe.contains(b)) issues.add(new Issue("CLIPPED",n,null,null));
            for (Fold f : folds) {
                if (f.crosses(safe) && f.crosses(b))
                    issues.add(new Issue(f.start==f.end?"SEAM":"HINGE",n,null,f));
            }
            if (!n.interactive) continue;
            if (b.width()<min || b.height()<min) issues.add(new Issue("SMALL_TARGET",n,null,null));
            taps.add(n);
        }
        taps.sort(Comparator.comparingInt(n->n.bounds.top));
        for (int i=0;i<taps.size();i++) {
            Node a=taps.get(i);
            for (int j=i+1;j<taps.size();j++) {
                Node b=taps.get(j);
                if (b.bounds.top>=a.bounds.bottom) break;
                if (!a.bounds.intersects(b.bounds) || ancestor(a.path,b.path) || ancestor(b.path,a.path)) continue;
                if (issues.size()>=10000) throw new IllegalArgumentException("Too many collisions, split the capture");
                issues.add(new Issue("OVERLAP",a,b,null));
            }
        }
        return issues;
    }

    public static List<Box> panes(Box safe,List<Fold> folds) {
        List<Box> panes=Collections.singletonList(safe);
        for (Fold f:folds) {
            if (!f.crosses(safe)) continue;
            List<Box> next=new ArrayList<>();
            for (Box b:panes) {
                if (!f.crosses(b)) { next.add(b); continue; }
                if (f.vertical) {
                    if (b.left<f.start) next.add(new Box(b.left,b.top,f.start,b.bottom));
                    if (b.right>f.end) next.add(new Box(f.end,b.top,b.right,b.bottom));
                } else {
                    if (b.top<f.start) next.add(new Box(b.left,b.top,b.right,f.start));
                    if (b.bottom>f.end) next.add(new Box(b.left,f.end,b.right,b.bottom));
                }
            }
            panes=next;
        }
        return panes;
    }

    /** Layout one or two independent scrolling panels. Never allocate across a hinge. */
    public static List<Box> slots(Box safe,float density,List<Fold> folds,int count,boolean rtl) {
        if (count!=1 && count!=2) throw new IllegalArgumentException("Expected 1 or 2 panels");
        int min=minTarget(density);
        List<Box> available=new ArrayList<>();
        for (Box b:panes(safe,folds)) if (b.height()>=min && b.width()>=min) available.add(b);
        if (available.isEmpty()) return Collections.emptyList();
        available.sort((a,b)->Long.compare(b.area(),a.area()));
        Box a=available.get(0);
        if (count==1) return Collections.singletonList(a);
        if (available.size()>=2) {
            Box b=available.get(1);
            if (b.width()>=Math.min(a.width(),Math.round(160*density)) || a.height()<min*2) {
                boolean swap=a.top!=b.top ? a.top>b.top : (rtl ? a.left<b.left : a.left>b.left);
                return swap ? Arrays.asList(b,a) : Arrays.asList(a,b);
            }
        }
        if (a.width()>=600*density || (a.height()<min*2 && a.width()>=min*2)) {
            int x=a.left+a.width()/2;
            Box left=new Box(a.left,a.top,x,a.bottom), right=new Box(x,a.top,a.right,a.bottom);
            return rtl ? Arrays.asList(right,left) : Arrays.asList(left,right);
        }
        if (a.height()<min*2) return Collections.emptyList();
        int y=a.top+a.height()/2;
        return Arrays.asList(new Box(a.left,a.top,a.right,y),new Box(a.left,y,a.right,a.bottom));
    }
}
