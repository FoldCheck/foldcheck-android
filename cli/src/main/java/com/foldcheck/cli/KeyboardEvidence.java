package com.foldcheck.cli;

import com.foldcheck.core.Geometry.*;
import java.util.*;
import java.util.regex.*;

/** One display, one focused app, one stable input-method snapshot. No text is reported. */
final class KeyboardEvidence {
    static final String CAPTURE=
        "dumpsys window displays | grep -E '^[[:space:]]*(Display: mDisplayId=|mCurrentFocus=|mRotation=[0-3] |mDisplayFrame=|InsetsSource id=[^ ]+ type=(ime|navigationBars) )'; "+
        "dumpsys input_method | grep -Eo 'm(InputShown|IsFullscreen|ExtractViewHidden)=(true|false)'";
    record State(String mode,Box display,Box bounds){}
    private static String one(String text,String regex){
        Matcher m=Pattern.compile(regex,Pattern.MULTILINE).matcher(text);
        if(!m.find())throw new IllegalArgumentException();
        String match=m.group(1);
        if(m.find())throw new IllegalArgumentException();
        return match;
    }
    private static boolean flag(String text,String name){
        return one(text,"(?:^|\\s)"+name+"=(true|false)(?=\\s|$)").equals("true");
    }
    private static int[] numbers(String str){
        String[] parts=str.split("[^0-9]+");
        int[] ns=new int[parts.length];
        for(int i=0;i<parts.length;i++)ns[i]=Integer.parseInt(parts[i]);
        return ns;
    }
    private static boolean spansWidth(String text,Box screen,Box keyboard){
        if(keyboard.left==0 && keyboard.right==screen.right)return true;
        // A side navigation bar can consume a strip of the landscape screen.
        // Only accept the narrower keyboard if the measured bar exactly fills it.
        String nav=one(text,"^\\h*InsetsSource id=\\S+ type=navigationBars (.*)$");
        if(!flag(nav,"visible"))return false;
        int[] r=numbers(one(nav,"^frame=\\[(\\d+,\\d+\\]\\[\\d+,\\d+)\\]"));
        Box bar=new Box(r[0],r[1],r[2],r[3]);
        return bar.top==0 && bar.bottom==screen.bottom &&
            (keyboard.left==0 && keyboard.right==bar.left && bar.right==screen.right ||
             keyboard.right==screen.right && keyboard.left==bar.right && bar.left==0);
    }
    static State parse(String text,String target,Scan scan){
        if(text==null || text.length()>32768)return null;
        try {
            if(!one(text,"^\\h*Display: mDisplayId=(\\d+)").equals("0") ||
                !one(text,"^\\h*mCurrentFocus=(.*)$").matches("Window\\{\\S+ u\\d+ "+Pattern.quote(target)+"/[^}]+\\}") ||
                !one(text,"^\\h*mRotation=([0-3])\\b").equals(String.valueOf(scan.rotation)))return null;
            int[] wh=numbers(one(text,"^\\h*mDisplayFrame=Rect\\(0, 0 - (\\d+, \\d+)\\)"));
            Box screen=new Box(0,0,wh[0],wh[1]);
            if(!screen.contains(scan.window))return null;
            String source=one(text,"^\\h*InsetsSource id=\\S+ type=ime (.*)$");
            boolean shown=flag(text,"mInputShown"),full=flag(text,"mIsFullscreen");
            boolean extract=!flag(text,"mExtractViewHidden");
            if(flag(source,"visible")!=shown)return null;
            if(!shown)return full?null:new State("HIDDEN",screen,null);
            if(full && extract)return new State("FULLSCREEN",screen,screen);
            String rect=one(source,"^frame=\\[(\\d+,\\d+\\]\\[\\d+,\\d+)\\]");
            if(source.contains("visibleFrame=") && !source.contains("visibleFrame=["+rect+"]"))return null;
            int[] r=numbers(rect);
            Box keyboard=new Box(r[0],r[1],r[2],r[3]);
            if(!screen.contains(keyboard) || keyboard.bottom!=screen.bottom ||
                    !spansWidth(text,screen,keyboard) || keyboard.top==0)return null;
            return new State("DOCKED",screen,keyboard);
        }catch(IllegalArgumentException invalid){return null;}
    }
    static void inspect(Scan scan,Scan.Report r,State k){
        if(k==null){
            r.unknown.add("无法确认键盘范围，请在窗口和输入法稳定后复测");
        }else{
            r.keyboard=k;
            if(k.mode.equals("FULLSCREEN")){
                r.issues.add(new Issue("IME_FULLSCREEN",new Node("ime","",null,false),null,null));
                r.fixes.put("IME_FULLSCREEN","输入法切到了全屏编辑，底下的应用按钮暂时无法点按。请求保留应用内输入，并确认剩余空间能容纳操作。");
            }else if(k.bounds!=null){
                for(Node n:scan.nodes)if(n.interactive && k.bounds.intersects(n.bounds)){
                    r.issues.add(new Issue("IME_OVERLAP",n,null,null));
                    r.fixes.put("IME_OVERLAP","控件进入键盘区域。按输入法占用高度重排操作区，滚动到当前输入框。");
                }
            }
        }
        r.status=r.status();
    }
}
