package com.foldcheck.core;

import org.junit.Test;
import java.util.*;
import static com.foldcheck.core.Geometry.*;
import static org.junit.Assert.*;

public class GeometryTest {
    private static final Box SAFE = new Box(10, 40, 1010, 780);
    private static final Fold BOOK = new Fold(true, 400, 400, true);
    private static final Fold TABLE = new Fold(false, 300, 316, true);
    private static final Fold FLAT = new Fold(true, 400, 400, false);

    private static Node tap(String path, int x, int y, int w, int h) {
        return new Node(path, path, new Box(x, y, x+w, y+h), true);
    }
    private static List<String> codes(Fold fold, Node... nodes) {
        List<String> result = new ArrayList<>();
        for (Issue i : inspect(SAFE, 2, Collections.singletonList(fold), Arrays.asList(nodes))) result.add(i.code);
        return result;
    }
    @Test public void flatAndEdgeContactAreSafe() {
        assertTrue(codes(FLAT, tap("1", 350, 100, 100, 100)).isEmpty());
        assertTrue(codes(BOOK, tap("1", 304, 40, 96, 96), tap("2", 400, 40, 96, 96)).isEmpty());
        assertTrue(codes(TABLE, tap("1", 50, 316, 96, 96)).isEmpty());
    }
    @Test public void distinguishLineFromOcclusionAndTextFromTarget() {
        assertEquals(Arrays.asList("SEAM"), codes(BOOK, tap("1", 350, 100, 96, 96)));
        assertEquals(Arrays.asList("HINGE"), codes(TABLE, new Node("h","1",new Box(100,280,200,304),false)));
        assertEquals(Arrays.asList("SMALL_TARGET"), codes(FLAT,tap("1",10,40,95,96)));
        assertEquals(Arrays.asList("CLIPPED"), codes(FLAT,tap("1",9,40,96,96)));
        assertEquals(Arrays.asList("OUTSIDE"), codes(FLAT,tap("1",1100,40,96,96)));
    }
    @Test public void nestedControlsDoNotCollideButSiblingsDo() {
        assertTrue(codes(BOOK, tap("1",100,90,200,200),tap("1/1",120,100,110,110)).isEmpty());
        assertEquals(Arrays.asList("OVERLAP"), codes(BOOK, tap("1",100,90,200,200),tap("10",120,100,110,110)));
    }
    @Test public void splitOffCenterMultipleFoldsAndOffsetWindow() {
        List<Box> panes = panes(SAFE, Arrays.asList(new Fold(true,700,720,true),BOOK,FLAT,BOOK));
        assertEquals(Arrays.asList(new Box(10,40,400,780),new Box(400,40,700,780),new Box(720,40,1010,780)),panes);
        assertEquals(Collections.singletonList(SAFE),panes(SAFE,Arrays.asList(new Fold(true,0,10,true),FLAT)));
        assertEquals(new Box(10,316,1010,780), slots(SAFE,1,Arrays.asList(TABLE),1,false).get(0));
    }
    @Test public void compactStacksWideSplitsAndRtlMirrors() {
        assertEquals(new Box(10,40,1010,410),slots(SAFE,2,Arrays.asList(FLAT),2,false).get(0));
        assertEquals(new Box(510,40,1010,780),slots(SAFE,1,Arrays.asList(FLAT),2,true).get(0));
        assertEquals(new Box(400,40,1010,780),slots(SAFE,1,Arrays.asList(BOOK),2,true).get(0));
        assertEquals(new Box(10,40,1010,300),slots(SAFE,1,Arrays.asList(TABLE),2,true).get(0));
    }
    @Test public void tinyPaneFallsBackAndImpossibleWindowFailsClosed() {
        List<Box> fitted=slots(SAFE,2,Arrays.asList(new Fold(true,20,50,true)),2,false);
        assertEquals(50,fitted.get(0).left);
        assertEquals(50,fitted.get(1).left);
        assertTrue(slots(SAFE,2,Arrays.asList(new Fold(true,0,1000,true)),2,false).isEmpty());
        assertThrows(IllegalArgumentException.class,()->slots(SAFE,Float.NaN,Arrays.asList(BOOK),1,false));
    }
    @Test public void generatedRepairsMustFitWithoutCollisions() {
        Random r=new Random(12345);
        for (int i=0;i<3000;i++) {
            boolean v=r.nextBoolean();
            int pos=r.nextInt(v?1000:750);
            List<Fold> features=Arrays.asList(new Fold(v,pos,pos+r.nextInt(30),true));
            List<Box> repaired=slots(SAFE,1.5f,features,2,r.nextBoolean());
            assertEquals(2,repaired.size());
            List<Node> nodes=Arrays.asList(new Node("a","0",repaired.get(0),true),new Node("b","1",repaired.get(1),true));
            assertTrue(inspect(SAFE,1.5f,features,nodes).isEmpty());
        }
    }
}
