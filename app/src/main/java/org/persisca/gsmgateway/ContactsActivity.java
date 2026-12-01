package org.persisca.gsmgateway;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.text.InputType;
import android.view.View;
import android.widget.*;
import java.util.*;
import java.io.*;
import java.util.concurrent.*;
import org.json.*;

/** Local owner-only contact management. No exported Activity or network upload. */
public final class ContactsActivity extends Activity {
    private static final int IMPORT=71,EXPORT=72,PERMISSION=73,SYNC_PERMISSION=74,PAGE=40;
    private static final int INK=0xff162a30,MUTED=0xff52686d,ACCENT=0xff126653,PAPER=0xfff3f6f5,LINE=0xffcbd9d5;
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private LinearLayout controls,results;private TextView summary,pageLabel;
    private EditText search;private CheckBox sync,merge,photos;private Button previous,next;
    private PhonebookVault scope;private PrivatePhonebook book;private String tenant;private boolean busy,dead,hydrating,refreshRequested,hasNext;
    private int offset;private String query="";
    interface Work{void run()throws Exception;}
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(PAPER);
        LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(dp(18),dp(20),dp(18),dp(28));scroll.addView(root);setContentView(scroll);
        button(root,"‹  Back to Gateway",this::finish,false);
        label(root,"Contacts & Phonebook",26,INK,true);
        label(root,"Private directory",13,ACCENT,true);
        summary=label(root,"Opening encrypted phonebook…",14,MUTED,false);
        controls=panel(root);
        label(controls,"Import & backup",18,INK,true);
        label(controls,"Names and valid telephone numbers only. Your original phone contacts will not be modified.",13,MUTED,false);
        merge=new CheckBox(this);merge.setText("Merge missing numbers into matching contacts");merge.setTextColor(INK);merge.setChecked(true);controls.addView(merge);
        photos=new CheckBox(this);photos.setText("Include Android contact photos (optional)");photos.setTextColor(INK);controls.addView(photos);
        button(controls,"Import Android contacts",this::askAndroid,true);
        button(controls,"Remove imported photos",()->new AlertDialog.Builder(this).setTitle("Remove imported contact photos?").setMessage("Remove private Gateway thumbnails only. Original contacts and messages are unchanged. iPhone image caches may retain previous images.").setNegativeButton("Cancel",null).setPositiveButton("Remove",(d,w)->task(()->{int n=book.clearPhotos(tenant);changed();main.post(()->toast(n+" photos removed"));})).show(),false);
        button(controls,"Import VCF / vCard file",()->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),IMPORT),false);
        button(controls,"Export contacts (.vcf)",this::chooseExport,false);
        sync=new CheckBox(this);sync.setText("Automatic Android contact sync");sync.setTextColor(INK);controls.addView(sync);
        label(controls,"Off by default. While Gateway runs, sync adds contacts, fills missing numbers and updates names of untouched imported contacts. No deletions. A deleted imported contact may return while sync is enabled.",12,MUTED,false);
        sync.setOnCheckedChangeListener((v,checked)->{
            if(hydrating||busy||book==null)return;
            if(checked){
                setChecked(false);
                new AlertDialog.Builder(this).setTitle("Enable automatic contact sync?")
                    .setMessage("Copy names and phone numbers into the paired account's encrypted Gateway phonebook while the service runs. Your iPhone can access them. Original Android contacts stay unchanged. No cloud.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Enable",(d,w)->{
                        if(!AndroidContacts.allowed(this))requestPermissions(new String[]{android.Manifest.permission.READ_CONTACTS},SYNC_PERMISSION);else setAuto(true);
                    }).show();
            }else setAuto(false);
        });
        LinearLayout manager=panel(controls);
        label(manager,"Manage contacts",18,INK,true);
        search=new EditText(this);search.setSingleLine(true);search.setHint("Search name or phone");search.setInputType(InputType.TYPE_CLASS_TEXT);search.setTextColor(INK);manager.addView(search);
        button(manager,"Search / refresh",()->{query=search.getText().toString().trim();offset=0;loadPage();},false);
        button(manager,"Add contact",()->edit(null),false);
        pageLabel=label(manager,"",13,MUTED,false);
        LinearLayout nav=new LinearLayout(this);nav.setOrientation(0);manager.addView(nav);
        previous=button(nav,"Previous",()->{offset=Math.max(0,offset-PAGE);loadPage();},false);
        next=button(nav,"Next",()->{offset+=PAGE;loadPage();},false);
        previous.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));next.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        results=new LinearLayout(this);results.setOrientation(1);manager.addView(results);
        task(()->{
            GatewayConfig cfg=GatewayConfig.load(this);PalProbe.Identity identity;
            char[] password=cfg.certificatePassword.toCharArray();
            try(InputStream in=cfg.generated?new FileInputStream(LocalIdentity.p12(this)):getContentResolver().openInputStream(Uri.parse(cfg.certificateUri))){
                if(in==null)throw new IOException();identity=PalProbe.identity(in,password);
            }finally{Arrays.fill(password,'\0');}
            PhonebookVault s=new PhonebookVault(this,cfg,identity.spki);String t=s.lastTenant();
            if(t==null)t=new LpcIdentityStore(this,cfg,identity.spki).savedTenant();
            if(t==null){main.post(()->{if(!dead)summary.setText("No paired account found. Start Gateway and sign in from Brekeke once, then reopen this screen.");});return;}
            if(!t.matches("[A-Za-z0-9._-]{0,64}"))throw new SecurityException();
            s.rememberTenant(t);
            PrivatePhonebook pb=PhonebookVault.book(this,cfg,identity.spki);
            boolean enabled=s.autoSync(t);String chosen=t;
            main.post(()->{if(dead)return;scope=s;tenant=chosen;book=pb;setChecked(enabled);refreshRequested=true;});
        });
    }
    private int dp(int n){return Math.round(getResources().getDisplayMetrics().density*n);}
    private GradientDrawable shape(int color,int border){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(10));if(border!=0)d.setStroke(dp(1),border);return d;}
    private TextView label(LinearLayout p,String text,int size,int color,boolean bold){TextView v=new TextView(this);v.setText(text);v.setTextSize(size);v.setTextColor(color);if(bold)v.setTypeface(Typeface.DEFAULT,Typeface.BOLD);v.setPadding(0,dp(6),0,dp(6));p.addView(v);return v;}
    private LinearLayout panel(LinearLayout p){LinearLayout v=new LinearLayout(this);v.setOrientation(1);v.setPadding(dp(14),dp(14),dp(14),dp(14));v.setBackground(shape(Color.WHITE,LINE));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,dp(12),0,0);p.addView(v,lp);return v;}
    private Button button(LinearLayout p,String name,Runnable r,boolean primary){Button b=new Button(this);b.setAllCaps(false);b.setText(name);b.setTextColor(primary?Color.WHITE:ACCENT);b.setTextSize(15);b.setMinHeight(dp(48));b.setBackground(shape(primary?ACCENT:Color.WHITE,primary?0:LINE));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,dp(5),0,dp(5));p.addView(b,lp);b.setOnClickListener(v->r.run());return b;}
    private void enabled(View v,boolean yes){v.setEnabled(yes);if(v instanceof android.view.ViewGroup){android.view.ViewGroup g=(android.view.ViewGroup)v;for(int i=0;i<g.getChildCount();i++)enabled(g.getChildAt(i),yes);}}
    private void setChecked(boolean value){hydrating=true;sync.setChecked(value);hydrating=false;}
    private void toast(String text){if(!dead)Toast.makeText(this,text,Toast.LENGTH_LONG).show();}
    private void task(Work w){
        if(busy||dead)return;busy=true;enabled(controls,false);
        io.execute(()->{try{if(scope!=null&&!tenant.equals(scope.lastTenant()))throw new SecurityException("Paired account changed");w.run();}catch(Exception e){GatewayLog.add(this,"Contact operation unavailable: "+e.getClass().getSimpleName());main.post(()->toast("Contact operation failed. Check permission, file format or capacity."));}finally{main.post(()->{if(dead)return;busy=false;enabled(controls,book!=null);previous.setEnabled(book!=null&&offset>0);next.setEnabled(book!=null&&hasNext);if(book==null&&summary.getText().toString().startsWith("Opening"))summary.setText("Phonebook unavailable. Check Gateway setup and pair first.");if(refreshRequested){refreshRequested=false;loadPage();}});}});
    }
    private void changed(){GatewayService.phonebookChanged();main.post(()->{if(!dead){offset=0;refreshRequested=true;if(!busy){refreshRequested=false;loadPage();}}});}
    private void loadPage(){
        if(book==null||busy||dead)return;final String q=query;final int start=offset;
        task(()->{
            int total=book.count(tenant);JSONObject p=new JSONObject().put("search_text",q).put("offset",start).put("limit",PAGE);
            JSONArray rows=book.list(tenant,p);List<JSONObject> contacts=new ArrayList<>();
            for(int i=0;i<rows.length();i++)contacts.add(book.get(tenant,new JSONObject().put("aid",rows.getJSONObject(i).getString("aid"))));
            main.post(()->{
                if(dead)return;summary.setText(total+" contacts · Paired account "+(tenant.isEmpty()?"(default tenant)":"("+tenant+")"));
                pageLabel.setText(contacts.isEmpty()?"No matching contacts":(start+1)+"–"+(start+contacts.size()));
                results.removeAllViews();
                for(JSONObject o:contacts){
                    LinearLayout row=panel(results);label(row,o.optString("display_name","Unnamed"),16,INK,true);
                    List<String> numbers=PrivatePhonebook.numbers(o.optJSONObject("info"));
                    label(row,String.join("\n",numbers),14,MUTED,false);
                    button(row,"Edit",()->edit(o),false);
                    button(row,"Add SMS recipient",()->chooseRecipient(numbers),false);
                    button(row,"Delete",()->confirmDelete(o),false);
                }
                hasNext=contacts.size()==PAGE;
            });
        });
    }
    private void askAndroid(){
        new AlertDialog.Builder(this).setTitle("Import Android contacts?")
            .setMessage("Copy names and phone numbers, and photos if selected, into the private Gateway phonebook, accessible by your paired iPhone. No original contacts will be modified.")
            .setNegativeButton("Cancel",null).setPositiveButton("Continue",(d,w)->{if(!AndroidContacts.allowed(this))requestPermissions(new String[]{android.Manifest.permission.READ_CONTACTS},PERMISSION);else importAndroid();}).show();
    }
    private void importAndroid(){boolean mergeValue=merge.isChecked(),includePhotos=photos.isChecked();task(()->importList(AndroidContacts.read(this,includePhotos),mergeValue));}
    private void importList(List<ContactTransfer.Contact> data,boolean mergeValue)throws Exception{
        PrivatePhonebook.ImportResult r=book.importContacts(tenant,data,mergeValue);
        main.post(()->toast("Added "+r.added+" · Merged "+r.merged+" · Updated "+r.updated+" · Skipped "+r.skipped+" · Photos "+r.photos+" · Photo storage skips "+r.photosSkipped));
        changed();
    }
    private void chooseExport(){
        new AlertDialog.Builder(this).setTitle("Export private contacts?")
            .setMessage("The exported VCF is not encrypted. It contains names and phone numbers; save it only in a trusted location.")
            .setNegativeButton("Cancel",null).setPositiveButton("Export",(d,w)->startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("text/x-vcard").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"GSM-Gateway-Contacts.vcf"),EXPORT)).show();
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);if(result!=RESULT_OK||data==null||data.getData()==null||book==null)return;Uri uri=data.getData();
        if(request==IMPORT){boolean mergeValue=merge.isChecked();new AlertDialog.Builder(this).setTitle("Import selected VCF?")
            .setMessage("Names and valid phone numbers will be copied into the private paired account.")
            .setNegativeButton("Cancel",null).setPositiveButton("Import",(d,w)->task(()->{try(InputStream in=getContentResolver().openInputStream(uri)){if(in==null)throw new IOException();importList(ContactTransfer.read(in),mergeValue);}})).show();}
        else if(request==EXPORT)task(()->{try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new IOException();ContactTransfer.write(book.snapshot(tenant),out);}main.post(()->toast("Contacts exported"));});
    }
    private void setAuto(boolean value){task(()->{scope.autoSync(tenant,value);main.post(()->{if(!dead)setChecked(value);toast(value?"Automatic sync enabled while Gateway runs":"Automatic sync disabled");});});}
    @Override public void onRequestPermissionsResult(int request,String[] p,int[] g){
        super.onRequestPermissionsResult(request,p,g);if((request==PERMISSION||request==SYNC_PERMISSION)&&AndroidContacts.allowed(this)){if(request==PERMISSION)importAndroid();else setAuto(true);}else if(request==PERMISSION||request==SYNC_PERMISSION)toast("Contacts permission not granted");
    }
    private void edit(JSONObject old){
        if(book==null)return;LinearLayout form=new LinearLayout(this);form.setOrientation(1);form.setPadding(dp(20),dp(10),dp(20),dp(8));
        EditText name=new EditText(this);name.setSingleLine(true);name.setHint("Display name");form.addView(name);
        EditText phones=new EditText(this);phones.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);phones.setMinLines(3);phones.setMaxLines(8);phones.setHint("One phone number per line");form.addView(phones);
        String id=old==null?"":old.optString("aid");if(old!=null){name.setText(old.optString("display_name"));phones.setText(String.join("\n",PrivatePhonebook.numbers(old.optJSONObject("info"))));}
        new AlertDialog.Builder(this).setTitle(old==null?"Add contact":"Edit contact").setView(form).setNegativeButton("Cancel",null).setPositiveButton("Save",(d,w)->{
            String n=name.getText().toString(),p=phones.getText().toString();task(()->{book.editLocal(tenant,id,n,Arrays.asList(p.split("\\r?\\n")));changed();main.post(()->toast("Contact saved"));});
        }).show();
    }
    private void confirmDelete(JSONObject old){new AlertDialog.Builder(this).setTitle("Delete Gateway contact?")
        .setMessage("Only the Gateway copy is removed. SMS history and the phone's original contacts are not deleted. Automatic sync may add it again.")
        .setNegativeButton("Cancel",null).setPositiveButton("Delete",(d,w)->task(()->{book.delete(tenant,new JSONObject().put("aid",new JSONArray().put(old.getString("aid"))));changed();})).show();}
    private void chooseRecipient(List<String> numbers){
        if(numbers.isEmpty()){toast("No usable number");return;}
        new AlertDialog.Builder(this).setTitle("Select SMS recipient").setItems(numbers.toArray(new String[0]),(d,w)->task(()->{
            SettingsVault v=new SettingsVault(this);if(!v.prefs.getBoolean("smsReceive",false)||!SmsStore.get(this).bindOwner(tenant))throw new SecurityException();
            String peer=SmsStore.get(this).addRecipient(numbers.get(w));GatewayService.smsDirectoryChanged(peer);main.post(()->toast("SMS recipient added; refresh Brekeke UC if needed"));
        })).setNegativeButton("Cancel",null).show();
    }
    @Override protected void onDestroy(){dead=true;io.shutdown();super.onDestroy();}
}
