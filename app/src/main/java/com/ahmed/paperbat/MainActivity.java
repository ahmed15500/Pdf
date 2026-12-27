package com.ahmed.paperbat;
import android.app.*;import android.content.*;import android.database.Cursor;import android.graphics.*;import android.graphics.pdf.*;
import android.net.Uri;import android.os.*;import android.provider.*;import android.text.*;import android.view.*;import android.widget.*;
import java.io.*;import java.net.*;import java.util.*;import org.json.*;
public class MainActivity extends Activity{
 static final int VERSION=1;
 static final int BG=0xFF1C1E21,SURF=0xFF242526,TXT=0xFFE4E6EB,MUT=0xFFB0B3B8,ACC=0xFF7B2FF7,SOFT=0xFF2D2145,BORD=0xFF3A3B3C;
 LinearLayout root; Uri cur; String curName=""; PdfRenderer renderer; ParcelFileDescriptor pfd; int page=0,pages=0; float zoom=1f;
 ImageView pageImg; TextView pageInfo; Path sigPath=new Path(); Bitmap sigBmp; Canvas sigCanvas; boolean annotate=false;
 ArrayList<Path> marks=new ArrayList<>();
 int dp(int v){return (int)(v*getResources().getDisplayMetrics().density);}
 TextView tv(String s,int sp,int col,boolean bold){TextView t=new TextView(this);t.setText(s);t.setTextSize(sp);t.setTextColor(col);if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);return t;}
 Button btn(String s,boolean main){Button b=new Button(this);b.setText(s);b.setTextColor(main?Color.WHITE:TXT);b.setAllCaps(false);
  android.graphics.drawable.GradientDrawable g=new android.graphics.drawable.GradientDrawable();g.setColor(main?ACC:SURF);g.setCornerRadius(dp(999));b.setBackground(g);return b;}
 LinearLayout col(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
 LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
 void pad(View v,int a,int b,int c,int d){v.setPadding(dp(a),dp(b),dp(c),dp(d));}
 protected void onCreate(Bundle s){super.onCreate(s);
  root=col();root.setBackgroundColor(BG);setContentView(root);
  if(getIntent()!=null&&getIntent().getData()!=null){openPdf(getIntent().getData());}else home();
  checkUpdate(false);
 }
 protected void onResume(){super.onResume();checkUpdate(true);}
 void clear(){root.removeAllViews();}
 void header(String title,String sub){
  LinearLayout h=row();pad(h,20,20,20,8);
  TextView logo=tv("🦇",20,Color.WHITE,true);logo.setGravity(Gravity.CENTER);
  android.graphics.drawable.GradientDrawable g=new android.graphics.drawable.GradientDrawable();g.setColor(ACC);g.setCornerRadius(dp(10));logo.setBackground(g);
  h.addView(logo,new LinearLayout.LayoutParams(dp(40),dp(40)));
  LinearLayout t=col();pad(t,12,0,0,0);t.addView(tv(title,20,TXT,true));t.addView(tv(sub,12,MUT,false));h.addView(t);
  root.addView(h);
 }
 void home(){
  clear();closeRenderer();header("ملفاتي","Paperbat · كل حاجة على جهازك بس");
  EditText search=new EditText(this);search.setHint("ابحث في ملفاتك");search.setHintTextColor(MUT);search.setTextColor(TXT);search.setSingleLine(true);
  android.graphics.drawable.GradientDrawable g=new android.graphics.drawable.GradientDrawable();g.setColor(SURF);g.setCornerRadius(dp(999));search.setBackground(g);pad(search,16,10,16,10);
  LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(dp(20),dp(8),dp(20),dp(8));root.addView(search,lp);
  ScrollView sv=new ScrollView(this);LinearLayout list=col();pad(list,20,4,20,4);sv.addView(list);
  root.addView(sv,new LinearLayout.LayoutParams(-1,0,1));
  Runnable fill=()->{list.removeAllViews();String q=search.getText().toString().trim();
   List<String[]> rec=recents();int shown=0;
   for(String[] r:rec){if(!q.isEmpty()&&!r[1].contains(q))continue;shown++;
    LinearLayout it=row();pad(it,0,12,0,12);
    TextView th=tv("PDF",10,ACC,true);th.setGravity(Gravity.CENTER);
    android.graphics.drawable.GradientDrawable tg=new android.graphics.drawable.GradientDrawable();tg.setColor(SOFT);tg.setCornerRadius(dp(6));th.setBackground(tg);
    it.addView(th,new LinearLayout.LayoutParams(dp(40),dp(50)));
    LinearLayout tx=col();pad(tx,12,0,0,0);tx.addView(tv(r[1],14,TXT,true));tx.addView(tv(r[2],12,MUT,false));it.addView(tx);
    it.setOnClickListener(v->openPdf(Uri.parse(r[0])));list.addView(it);
    View div=new View(this);div.setBackgroundColor(BORD);list.addView(div,new LinearLayout.LayoutParams(-1,1));}
   if(shown==0)list.addView(tv("لسه ما فتحتش ملفات. دوس «افتح ملف» واختار PDF من تليفونك.",14,MUT,false));};
  fill.run();
  search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence a,int b,int c,int d){}public void onTextChanged(CharSequence a,int b,int c,int d){fill.run();}public void afterTextChanged(Editable e){}});
  Button tools=btn("الأدوات",false);tools.setOnClickListener(v->tools());
  LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(-1,-2);tp.setMargins(dp(20),dp(4),dp(20),dp(8));root.addView(tools,tp);
  Button open=btn("+ افتح ملف",true);open.setOnClickListener(v->pick(1,false));
  LinearLayout.LayoutParams op=new LinearLayout.LayoutParams(-1,-2);op.setMargins(dp(20),0,dp(20),dp(20));root.addView(open,op);
 }
 void tools(){
  clear();header("الأدوات","كلها تشتغل أوفلاين");
  String[][] cards={{"⧉","دمج","اجمع كذا ملف في واحد"},{"◍","ضغط","صغّر الحجم للإرسال"},{"✍","توقيع","وقّع بإصبعك"},{"⇄","تحويل لصور","كل صفحة صورة PNG"},{"✂","تقسيم","افصل صفحات معينة"},{"✎","تعليم","علّم على الصفحة واحفظ"}};
  ScrollView sv=new ScrollView(this);LinearLayout grid=col();pad(grid,20,8,20,8);sv.addView(grid);root.addView(sv,new LinearLayout.LayoutParams(-1,0,1));
  for(int i=0;i<cards.length;i+=2){LinearLayout r=row();
   for(int j=i;j<Math.min(i+2,cards.length);j++){final int k=j;LinearLayout c=col();pad(c,16,14,16,14);
    android.graphics.drawable.GradientDrawable g=new android.graphics.drawable.GradientDrawable();g.setColor(SURF);g.setCornerRadius(dp(16));c.setBackground(g);
    c.addView(tv(cards[j][0],20,ACC,true));c.addView(tv(cards[j][1],14,TXT,true));c.addView(tv(cards[j][2],12,MUT,false));
    c.setOnClickListener(v->toolAction(k));
    LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0,-2,1);cp.setMargins(dp(4),dp(4),dp(4),dp(4));r.addView(c,cp);}
   grid.addView(r);}
  Button back=btn("رجوع لملفاتي",false);back.setOnClickListener(v->home());
  LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-1,-2);bp.setMargins(dp(20),dp(8),dp(20),dp(20));root.addView(back,bp);
 }
 void toolAction(int k){
  if(k==0)pick(10,true);
  else if(k==1)pick(11,false);
  else if(k==2){if(cur==null)pick(12,false);else signScreen();}
  else if(k==3)pick(13,false);
  else if(k==4)pick(14,false);
  else {if(cur==null)pick(15,false);else {annotate=true;reader();toast("ارسم بإصبعك على الصفحة وبعدين دوس حفظ التعليم");}}
 }
 void pick(int code,boolean multi){
  Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("application/pdf");i.addCategory(Intent.CATEGORY_OPENABLE);
  i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
  if(multi)i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
  startActivityForResult(i,code);
 }
 protected void onActivityResult(int req,int res,Intent data){
  super.onActivityResult(req,res,data);if(res!=RESULT_OK||data==null)return;
  try{
   if(req==10){List<Uri> us=new ArrayList<>();
    if(data.getClipData()!=null)for(int i=0;i<data.getClipData().getItemCount();i++)us.add(data.getClipData().getItemAt(i).getUri());
    else if(data.getData()!=null)us.add(data.getData());
    for(Uri u:us)persist(u);
    if(us.size()<2){toast("اختار ملفين على الأقل للدمج");return;}
    work("بدمج…",()->writePdf("paperbat-merged.pdf",us,1.5f,null));return;}
   Uri u=data.getData();if(u==null)return;persist(u);
   if(req==1)openPdf(u);
   else if(req==11)work("بضغط…",()->writePdf(base(u)+"-compressed.pdf",Arrays.asList(u),0.9f,null));
   else if(req==12){openPdf(u);signScreen();}
   else if(req==13)work("بحوّل لصور…",()->toImages(u));
   else if(req==14)splitDialog(u);
   else if(req==15){annotate=true;openPdf(u);toast("ارسم على الصفحة وبعدين حفظ التعليم");}
  }catch(Exception e){toast("حصلت مشكلة: "+e.getMessage());}
 }
 void persist(Uri u){try{getContentResolver().takePersistableUriPermission(u,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception ignored){}}
 String nameOf(Uri u){String n="ملف.pdf";try(Cursor c=getContentResolver().query(u,null,null,null,null)){
  if(c!=null&&c.moveToFirst()){int i=c.getColumnIndex(OpenableColumns.DISPLAY_NAME);if(i>=0&&c.getString(i)!=null)n=c.getString(i);}}catch(Exception ignored){}return n;}
 String base(Uri u){String n=nameOf(u);return n.toLowerCase().endsWith(".pdf")?n.substring(0,n.length()-4):n;}
 List<String[]> recents(){List<String[]> out=new ArrayList<>();String s=getSharedPreferences("p",0).getString("rec","[]");
  try{JSONArray a=new JSONArray(s);for(int i=0;i<a.length();i++){JSONObject o=a.getJSONObject(i);out.add(new String[]{o.getString("u"),o.getString("n"),o.optString("m","")});}}catch(Exception ignored){}return out;}
 void addRecent(Uri u,String meta){List<String[]> r=recents();r.removeIf(x->x[0].equals(u.toString()));
  r.add(0,new String[]{u.toString(),nameOf(u),meta});while(r.size()>30)r.remove(r.size()-1);
  JSONArray a=new JSONArray();try{for(String[] x:r){JSONObject o=new JSONObject();o.put("u",x[0]);o.put("n",x[1]);o.put("m",x[2]);a.put(o);}}catch(Exception ignored){}
  getSharedPreferences("p",0).edit().putString("rec",a.toString()).apply();}
 void closeRenderer(){try{if(renderer!=null)renderer.close();if(pfd!=null)pfd.close();}catch(Exception ignored){}renderer=null;pfd=null;}
 void openPdf(Uri u){
  try{closeRenderer();cur=u;curName=nameOf(u);
   pfd=getContentResolver().openFileDescriptor(u,"r");renderer=new PdfRenderer(pfd);pages=renderer.getPageCount();page=0;zoom=1f;marks.clear();
   addRecent(u,pages+" صفحة");reader();
  }catch(Exception e){toast("مش قادر أفتح الملف ده");home();}
 }
 void reader(){
  clear();header(curName,"صفحة "+(page+1)+" من "+pages+" · أوفلاين");
  pageInfo=tv("",12,MUT,false);pageInfo.setGravity(Gravity.CENTER);root.addView(pageInfo);
  FrameLayout fr=new FrameLayout(this);fr.setBackgroundColor(0xFF111214);
  pageImg=new ImageView(this);pageImg.setScaleType(ImageView.ScaleType.FIT_CENTER);
  fr.addView(pageImg,new FrameLayout.LayoutParams(-1,-1));
  root.addView(fr,new LinearLayout.LayoutParams(-1,0,1));
  pageImg.setOnTouchListener((v,ev)->{if(!annotate)return false;
   float x=ev.getX(),y=ev.getY();
   if(ev.getAction()==MotionEvent.ACTION_DOWN){Path p=new Path();p.moveTo(x,y);marks.add(p);}
   else if(ev.getAction()==MotionEvent.ACTION_MOVE&&!marks.isEmpty()){marks.get(marks.size()-1).lineTo(x,y);drawMarks();}
   return true;});
  LinearLayout nav=row();pad(nav,12,8,12,4);
  Button prev=btn("‹ اللي قبلها",false),next=btn("اللي بعدها ›",false),zin=btn("+",false),zout=btn("−",false);
  prev.setOnClickListener(v->{if(page>0){page--;marks.clear();showPage();}});
  next.setOnClickListener(v->{if(page<pages-1){page++;marks.clear();showPage();}});
  zin.setOnClickListener(v->{zoom=Math.min(3f,zoom*1.3f);showPage();});
  zout.setOnClickListener(v->{zoom=Math.max(0.6f,zoom/1.3f);showPage();});
  nav.addView(prev,new LinearLayout.LayoutParams(0,-2,1));nav.addView(zout);nav.addView(zin);nav.addView(next,new LinearLayout.LayoutParams(0,-2,1));
  root.addView(nav);
  LinearLayout bar=row();pad(bar,8,4,8,16);
  String[] labels={"✎ تعليم","✍ توقيع","⧉ أدوات","ملفاتي"};
  for(int i=0;i<labels.length;i++){final int k=i;Button b=btn(labels[i],false);
   b.setOnClickListener(v->{if(k==0){annotate=!annotate;toast(annotate?"ارسم على الصفحة":"التعليم وقف");reader();}
    else if(k==1)signScreen();else if(k==2)tools();else home();});
   bar.addView(b,new LinearLayout.LayoutParams(0,-2,1));}
  root.addView(bar);
  if(annotate){Button save=btn("حفظ التعليم كملف جديد",true);
   save.setOnClickListener(v->work("بحفظ…",()->writePdf(base(cur)+"-marked.pdf",Arrays.asList(cur),1.5f,"marks")));
   LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-1,-2);sp.setMargins(dp(20),0,dp(20),dp(16));root.addView(save,sp);}
  showPage();
 }
 Bitmap renderPage(PdfRenderer r,int idx,float scale){
  PdfRenderer.Page p=r.openPage(idx);
  int w=Math.max(1,(int)(p.getWidth()*scale)),h=Math.max(1,(int)(p.getHeight()*scale));
  Bitmap b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);b.eraseColor(Color.WHITE);
  p.render(b,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);p.close();return b;
 }
 Bitmap curBmp;
 void showPage(){if(renderer==null)return;
  pageInfo.setText("صفحة "+(page+1)+" من "+pages);
  new Thread(()->{Bitmap b=renderPage(renderer,page,1.6f*zoom);curBmp=b;
   runOnUiThread(()->{if(pageImg!=null)pageImg.setImageBitmap(b);});}).start();}
 void drawMarks(){if(curBmp==null||pageImg==null)return;
  Bitmap b=curBmp.copy(Bitmap.Config.ARGB_8888,true);Canvas c=new Canvas(b);
  Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);p.setColor(0x99FFE082);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(18);p.setStrokeCap(Paint.Cap.ROUND);
  float sx=(float)b.getWidth()/Math.max(1,pageImg.getWidth()),sy=(float)b.getHeight()/Math.max(1,pageImg.getHeight());
  for(Path path:marks){Path q=new Path(path);Matrix m=new Matrix();m.setScale(sx,sy);q.transform(m);c.drawPath(q,p);}
  pageImg.setImageBitmap(b);}
 void signScreen(){
  clear();header("وقّع هنا","ارسم توقيعك بإصبعك · التوقيع ما بيطلعش من تليفونك");
  sigBmp=Bitmap.createBitmap(900,450,Bitmap.Config.ARGB_8888);sigCanvas=new Canvas(sigBmp);sigPath=new Path();
  ImageView iv=new ImageView(this);iv.setBackgroundColor(SURF);iv.setImageBitmap(sigBmp);
  LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(-1,0,1);ip.setMargins(dp(20),dp(16),dp(20),dp(16));root.addView(iv,ip);
  iv.setOnTouchListener((v,ev)->{float x=ev.getX()*900f/Math.max(1,v.getWidth()),y=ev.getY()*450f/Math.max(1,v.getHeight());
   Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);p.setColor(ACC);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(7);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
   if(ev.getAction()==MotionEvent.ACTION_DOWN)sigPath.moveTo(x,y);
   else if(ev.getAction()==MotionEvent.ACTION_MOVE){sigPath.lineTo(x,y);sigCanvas.drawPath(sigPath,p);iv.setImageBitmap(sigBmp);}
   return true;});
  LinearLayout bs=row();pad(bs,20,0,20,20);
  Button clr=btn("امسح",false);clr.setOnClickListener(v->signScreen());
  Button put=btn("حط التوقيع على آخر صفحة",true);
  put.setOnClickListener(v->{if(cur==null){toast("افتح ملف الأول");return;}
   Bitmap sig=sigBmp.copy(Bitmap.Config.ARGB_8888,true);
   work("بحط التوقيع…",()->writePdf(base(cur)+"-signed.pdf",Arrays.asList(cur),1.5f,sig));});
  bs.addView(clr,new LinearLayout.LayoutParams(0,-2,1));bs.addView(put,new LinearLayout.LayoutParams(0,-2,1));root.addView(bs);
 }
 void splitDialog(Uri u){
  LinearLayout l=col();pad(l,20,8,20,8);
  EditText from=new EditText(this);from.setHint("من صفحة");from.setInputType(InputType.TYPE_CLASS_NUMBER);
  EditText to=new EditText(this);to.setHint("لصفحة");to.setInputType(InputType.TYPE_CLASS_NUMBER);
  l.addView(from);l.addView(to);
  new AlertDialog.Builder(this).setTitle("تقسيم").setView(l)
   .setPositiveButton("افصل",(d,w)->{try{int a=Integer.parseInt(from.getText().toString()),b=Integer.parseInt(to.getText().toString());
    work("بفصل…",()->writePdf(base(u)+"-pages"+a+"-"+b+".pdf",Arrays.asList(u),1.5f,new int[]{a,b}));}
    catch(Exception e){toast("اكتب أرقام صفحات صح");}})
   .setNegativeButton("إلغاء",null).show();
 }
 interface Job{String run()throws Exception;}
 void work(String msg,Job j){ProgressDialog pd=ProgressDialog.show(this,"Paperbat",msg,true,false);
  new Thread(()->{try{String out=j.run();runOnUiThread(()->{pd.dismiss();toast("اتحفظ في التنزيلات: "+out);});}
   catch(Exception e){runOnUiThread(()->{pd.dismiss();toast("ما نفعش: "+e.getMessage());});}}).start();}
 OutputStream downloadsOut(String name,String mime)throws Exception{
  ContentValues v=new ContentValues();v.put(MediaStore.Downloads.DISPLAY_NAME,name);v.put(MediaStore.Downloads.MIME_TYPE,mime);
  v.put(MediaStore.Downloads.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS+"/Paperbat");
  Uri u=getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,v);
  if(u==null)throw new IOException("مش قادر أكتب في التنزيلات");
  return getContentResolver().openOutputStream(u);}
 String writePdf(String outName,List<Uri> srcs,float scale,Object extra)throws Exception{
  PdfDocument doc=new PdfDocument();int pageNo=1;
  for(Uri src:srcs){
   try(ParcelFileDescriptor fd=getContentResolver().openFileDescriptor(src,"r");PdfRenderer r=new PdfRenderer(fd)){
    int a=0,b=r.getPageCount()-1;
    if(extra instanceof int[]){int[] rg=(int[])extra;a=Math.max(0,rg[0]-1);b=Math.min(r.getPageCount()-1,rg[1]-1);}
    for(int i=a;i<=b;i++){
     PdfRenderer.Page pg=r.openPage(i);int pw=pg.getWidth(),ph=pg.getHeight();pg.close();
     Bitmap bmp=renderPage(r,i,scale);
     if(extra instanceof Bitmap&&i==b){Canvas c=new Canvas(bmp);
      Bitmap sig=(Bitmap)extra;int sw=bmp.getWidth()/2,sh=sw*sig.getHeight()/sig.getWidth();
      c.drawBitmap(sig,null,new Rect(bmp.getWidth()-sw-40,bmp.getHeight()-sh-40,bmp.getWidth()-40,bmp.getHeight()-40),null);}
     if("marks".equals(extra)&&i==page&&src.equals(cur)&&pageImg!=null){
      Canvas c=new Canvas(bmp);Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);p.setColor(0x99FFE082);
      p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(18*scale/1.6f);p.setStrokeCap(Paint.Cap.ROUND);
      float sx=(float)bmp.getWidth()/Math.max(1,pageImg.getWidth()),sy=(float)bmp.getHeight()/Math.max(1,pageImg.getHeight());
      for(Path path:marks){Path q=new Path(path);Matrix m=new Matrix();m.setScale(sx,sy);q.transform(m);c.drawPath(q,p);}}
     PdfDocument.PageInfo info=new PdfDocument.PageInfo.Builder(pw,ph,pageNo++).create();
     PdfDocument.Page out=doc.startPage(info);
     out.getCanvas().drawBitmap(bmp,null,new Rect(0,0,pw,ph),null);doc.finishPage(out);bmp.recycle();
    }}}
  try(OutputStream os=downloadsOut(outName,"application/pdf")){doc.writeTo(os);}
  doc.close();return outName;}
 String toImages(Uri src)throws Exception{
  int n=0;try(ParcelFileDescriptor fd=getContentResolver().openFileDescriptor(src,"r");PdfRenderer r=new PdfRenderer(fd)){
   for(int i=0;i<r.getPageCount();i++){Bitmap b=renderPage(r,i,2f);
    try(OutputStream os=downloadsOut(base(src)+"-page"+(i+1)+".png","image/png")){b.compress(Bitmap.CompressFormat.PNG,100,os);}
    b.recycle();n++;}}
  return n+" صورة";}
 void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
 long lastCheck=0;
 void checkUpdate(boolean throttle){
  long now=System.currentTimeMillis();if(throttle&&now-lastCheck<60000)return;lastCheck=now;
  new Thread(()->{try{
   HttpURLConnection c=(HttpURLConnection)new URL("https://api.github.com/repos/ahmed15500/Pdf/releases/latest").openConnection();
   c.setRequestProperty("Accept","application/vnd.github+json");c.setConnectTimeout(8000);c.setReadTimeout(8000);
   if(c.getResponseCode()!=200)return;
   StringBuilder sb=new StringBuilder();try(BufferedReader br=new BufferedReader(new InputStreamReader(c.getInputStream()))){String l;while((l=br.readLine())!=null)sb.append(l);}
   JSONObject o=new JSONObject(sb.toString());String tag=o.optString("tag_name","v1");
   int remote=Integer.parseInt(tag.replaceAll("[^0-9]",""));
   if(remote<=VERSION)return;
   JSONArray assets=o.optJSONArray("assets");String url=null;
   if(assets!=null)for(int i=0;i<assets.length();i++){JSONObject a=assets.getJSONObject(i);
    if(a.optString("name").endsWith(".apk"))url=a.optString("browser_download_url");}
   if(url==null)return;final String dl=url;
   runOnUiThread(()->new AlertDialog.Builder(this).setTitle("في تحديث جديد")
    .setMessage("إصدار "+tag+" جاهز. أنزّله وأثبّته من جوا البرنامج؟")
    .setPositiveButton("حدّث دلوقتي",(d,w)->downloadUpdate(dl))
    .setNegativeButton("بعدين",null).show());
  }catch(Exception ignored){}}).start();}
 void downloadUpdate(String url){
  ProgressDialog pd=ProgressDialog.show(this,"Paperbat","بنزّل التحديث…",true,false);
  new Thread(()->{try{
   HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();c.setInstanceFollowRedirects(true);
   File f=new File(getCacheDir(),"Paperbat.apk");
   try(InputStream in=c.getInputStream();OutputStream os=new FileOutputStream(f)){byte[] buf=new byte[8192];int n;while((n=in.read(buf))>0)os.write(buf,0,n);}
   runOnUiThread(()->{pd.dismiss();
    Intent i=new Intent(Intent.ACTION_VIEW);
    i.setDataAndType(Uri.parse("content://com.ahmed.paperbat.apk/Paperbat.apk"),"application/vnd.android.package-archive");
    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_ACTIVITY_NEW_TASK);startActivity(i);});
  }catch(Exception e){runOnUiThread(()->{pd.dismiss();toast("التحديث ما نزلش، جرب تاني");});}}).start();}
 public void onBackPressed(){if(root.getChildCount()>0)home();}
}
