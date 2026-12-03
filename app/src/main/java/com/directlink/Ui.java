package com.directlink;
import android.app.*;import android.content.*;import android.content.res.ColorStateList;import android.graphics.Typeface;import android.graphics.drawable.*;import android.view.*;import android.widget.*;
final class Ui {
 static final int BG=0xff0b101b,CARD=0xff151e2e,EDGE=0xff29384e,FG=0xfff1f6ff,MUTED=0xffa6b4c9,ACCENT=0xff78e4cc;
 static int d(Context c,int v){return (int)(c.getResources().getDisplayMetrics().density*v+.5f);}
 static GradientDrawable shape(Context c,int color,int radius,int stroke){GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(d(c,radius));if(stroke!=0)g.setStroke(d(c,1),stroke);return g;}
 static LinearLayout column(Context c){LinearLayout l=new LinearLayout(c);l.setOrientation(1);return l;}
 static LinearLayout screen(Activity a){ScrollView s=new ScrollView(a);s.setFillViewport(true);s.setBackgroundColor(BG);LinearLayout l=column(a);l.setPadding(d(a,20),d(a,18),d(a,20),d(a,32));s.addView(l);a.setContentView(s);a.getWindow().setStatusBarColor(BG);a.getWindow().setNavigationBarColor(BG);return l;}
 static void add(LinearLayout l,View v,int gap){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=d(l.getContext(),gap);l.addView(v,p);}
 static TextView text(Context c,String s,int size,int color,boolean bold){TextView t=new TextView(c);t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));t.setLineSpacing(d(c,3),1f);return t;}
 static TextView title(Context c,String s,int size){return text(c,s,size,FG,true);}
 static TextView caption(Context c,String s){return text(c,s,13,MUTED,false);}
 static TextView tag(Context c,String s){TextView t=text(c,s,12,ACCENT,true);t.setLetterSpacing(.09f);return t;}
 static LinearLayout card(Context c){LinearLayout l=column(c);l.setBackground(shape(c,CARD,20,EDGE));l.setPadding(d(c,16),d(c,15),d(c,16),d(c,15));return l;}
 static LinearLayout hero(Context c){LinearLayout l=column(c);GradientDrawable g=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xff193e48,0xff172840,0xff171f32});g.setCornerRadius(d(c,24));g.setStroke(d(c,1),0xff365767);l.setBackground(g);l.setPadding(d(c,20),d(c,20),d(c,20),d(c,20));return l;}
 static Button button(Context c,String s,boolean primary,Runnable r){Button b=new Button(c);b.setAllCaps(false);b.setText(s);b.setTextSize(15);b.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));b.setTextColor(primary?0xff09211d:FG);b.setMinimumHeight(d(c,50));b.setMinHeight(d(c,50));b.setPadding(d(c,14),d(c,12),d(c,14),d(c,12));b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x3388b8ff),shape(c,primary?ACCENT:CARD,14,primary?0:EDGE),null));b.setStateListAnimator(null);b.setOnClickListener(v->r.run());return b;}
 static void section(LinearLayout l,String s){add(l,title(l.getContext(),s,19),22);}
 static void styleInput(EditText e){Context c=e.getContext();e.setTextColor(FG);e.setHintTextColor(MUTED);e.setTextSize(15);e.setPadding(d(c,12),d(c,13),d(c,12),d(c,13));e.setBackground(shape(c,BG,12,EDGE));}
 static void styleProgress(ProgressBar p){p.setProgressTintList(ColorStateList.valueOf(ACCENT));p.setProgressBackgroundTintList(ColorStateList.valueOf(EDGE));p.setIndeterminateTintList(ColorStateList.valueOf(ACCENT));p.setMinimumHeight(d(p.getContext(),10));}
 static void toast(Context c,String s){Toast.makeText(c,s,Toast.LENGTH_LONG).show();}
}
