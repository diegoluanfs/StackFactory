package com.diegoluan.stackfactory.economylab

import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import com.diegoluan.stackfactory.avatar.AvatarMeshPreview
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.WindowManager
import android.widget.*
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import java.util.UUID
import java.util.Locale
import java.util.concurrent.Executors

/** Debug-only integrated factory. No production wallet, ads, scores or Firebase credentials. */
class FactoryEmpireActivity:ComponentActivity(){
    private val io=Executors.newSingleThreadExecutor()
    private var tokens:ReauthLabTokenProvider?=null
    private var client:FactoryEmpireClient?=null
    private var view:FactoryView?=null
    private var cached:AccountSnapshot?=null
    private var offers:List<WorkerOffer> = emptyList()
    private var showAvatar=false;private var tab="Factory";private var busy=false;private var fresh=false
    private lateinit var root:LinearLayout;private lateinit var status:TextView;private lateinit var content:LinearLayout
    private lateinit var email:EditText;private lateinit var password:EditText;private lateinit var uid:EditText
    private val buttons=mutableListOf<Button>()
    private val bg=Color.rgb(13,22,34);private val panel=Color.rgb(27,42,57);private val accent=Color.rgb(82,226,207);private val muted=Color.rgb(174,190,207)
    private fun allowed()=(Build.HARDWARE.contains("ranchu")||Build.HARDWARE.contains("goldfish"))&&Settings.Global.getInt(contentResolver,Settings.Global.AIRPLANE_MODE_ON,0)==1&&Settings.Global.getInt(contentResolver,"wifi_on",1)==0&&Settings.Global.getInt(contentResolver,"mobile_data",1)==0&&FirebaseApp.getApps(this).all{FirebaseAuth.getInstance(it).currentUser==null}
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState);if(!allowed()){Toast.makeText(this,"Dedicated offline emulator required",Toast.LENGTH_LONG).show();finish();return}
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE);window.statusBarColor=bg;window.navigationBarColor=bg
        val scroll=ScrollView(this);root=column().apply{setPadding(dp(18),dp(18),dp(18),dp(24));setBackgroundColor(bg)};scroll.addView(root);setContentView(scroll)
        label(root,"STACKFACTORY",13,accent,true);label(root,"Factory Empire",30,Color.WHITE,true);label(root,"DEBUG LAB  /  Synthetic accounts only",12,muted)
        email=field("Synthetic email (@example.test)");password=field("Synthetic password",true);uid=field("Expected UID (sign-in only)")
        email.setText("${UUID.randomUUID()}@example.test");password.setText(UUID.randomUUID().toString())
        button(root,"Create synthetic account"){login(true)};button(root,"Sign in to synthetic account"){login(false)}
        button(root,"Sign out"){tokens?.logout();tokens=null;client=null;view=null;cached=null;offers=emptyList();fresh=false;showAvatar=false;password.setText("");status.text="Signed out";render()}
        status=label(root,"Sign in to open your factory.",14,accent)
        val nav=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL};root.addView(nav)
        for(t in listOf("Factory","Shop","Avatar","Workers")){button(nav,t){showAvatar=false;tab=t;render()}.layoutParams=LinearLayout.LayoutParams(0,dp(48),1f)}
        button(root,"Refresh server snapshot"){refresh()};button(root,"Recover pending operation"){val c=client?:return@button;work{val result=c.recover();{status.text=result;refresh()}}}
        button(root,"Revenue Lab · offline preview"){fresh=false;render();startActivity(Intent(this,RevenueLabActivity::class.java))}
        content=column();root.addView(content);render()
    }
    private fun login(create:Boolean){val e=email.text.toString();val p=password.text.toString();val u=uid.text.toString();tokens?.logout();tokens=null;client=null;view=null;cached=null;offers=emptyList();fresh=false;showAvatar=false;render();work{
        val provider=ReauthLabTokenProvider(e,p);val session=if(create)provider.signUp() else provider.signIn(u)
        val c=FactoryEmpireClient(provider,AndroidRequestJournal(this,"factory-v1"),AndroidRequestJournal(this,"workers-v1"),AndroidSnapshotStore(this,"factory-v1"));
        {tokens=provider;client=c;uid.setText(session.uid);password.setText("");status.text="Signed in";refresh()}
    }}
    private fun refresh(){val c=client?:return;work{
        val last=c.cached();val result=try{c.refresh() to c.offers()}catch(e:Exception){null};
        {if(result==null){view=null;cached=last;fresh=false;status.text="Server unavailable or invalid snapshot. Cached data is read-only."}else{view=result.first;cached=result.first.account;offers=result.second;fresh=!result.first.pending;status.text=if(fresh)"Server snapshot verified (at last refresh)" else "Pending command — recover before new actions"};render()}
    }}
    private fun mutate(action:()->String){if(!fresh)return;work{val s=action();{fresh=false;status.text=s;render();refresh()}}}
    private fun purchase(kind:String,id:String,title:String){val c=client?:return;if(!fresh)return;work{val q=c.quote(kind,id);{AlertDialog.Builder(this).setTitle(title).setMessage("Server quote: ${lm(q.costUnits)} LM. Confirm purchase of missing items? Synthetic wallet only.").setNegativeButton("Cancel",null).setPositiveButton("Confirm"){_,_->mutate{c.purchase(q)}}.show()}}}
    private fun equip(kind:String,id:String){val c=client?:return;val rev=view?.account?.revision?:return;mutate{c.equip(kind,id,rev)}}
    private fun hire(o:WorkerOffer){val c=client?:return;if(!fresh)return;AlertDialog.Builder(this).setTitle("Hire ${o.tier}?").setMessage("Cost ${lm(o.priceUnits)} LM · ${o.durationMs/60000} min · production cap ${lm(o.baseUnits)} LM. No guaranteed return. No automatic renewal.").setNegativeButton("Cancel",null).setPositiveButton("Hire"){_,_->mutate{c.hire(o)}}.show()}
    private fun work(action:()->(()->Unit)){
        if(busy||!allowed())return;busy=true;buttons.forEach{it.isEnabled=false}
        io.execute{try{check(allowed());val done=action();runOnUiThread{if(!isFinishing&&!isDestroyed){busy=false;buttons.forEach{it.isEnabled=true};if(allowed())done() else finish();render()}}}catch(_:Exception){runOnUiThread{if(!isFinishing&&!isDestroyed){busy=false;fresh=false;view=null;status.text="Request failed. Refresh or recover the original command; no balance assumed.";buttons.forEach{it.isEnabled=true};render()}}}}
    }
    private fun render(){if(!::content.isInitialized)return;buttons.removeAll{isDescendant(it,content)};content.removeAllViews();val a=view?.account?:cached
        if(a==null){card("Factory offline","No account snapshot available.");return}
        val p=FactoryCatalog.progress(a);val v=view;card("${lm(a.balanceUnits)} LM", "${if(fresh)"Server snapshot" else "Last known · read-only"}   /   Revision ${a.revision}")
        when(tab){
            "Factory"->{val box=card("${p.levelIndex} / 5 · ${p.level.uppercase()}","${p.paidOwned} / ${p.paidTotal} premium items owned · ${p.nextAt?.let{"Next level at $it"}?:"Maximum level"}");progress(box,p.paidOwned,p.paidTotal);label(content,"COLLECTION PROGRESS",14,accent,true);for(x in p.collections+p.showcases){val name=(FactoryCatalog.collections+FactoryCatalog.showcases).first{it.id==x.id}.title;val c=card(name,"${x.owned} / ${x.total} · ${if(x.owned==x.total)"Complete" else "In progress"}");progress(c,x.owned,x.total)};card("Manual gameplay","Existing manual game is separate. No manual medals or credits are invented by this laboratory.")}
            "Shop"->{label(content,"COLLECTIONS",14,accent,true);for(c in FactoryCatalog.collections){val owned=c.ids.all{FactoryCatalog.owned(a,it)};val box=card(c.title,"${c.ids.count{FactoryCatalog.owned(a,it)}} / ${c.ids.size} owned");if(!owned)button(box,"Get server quote",fresh){purchase("collection",c.id,c.title)}else button(box,"Equip collection",fresh){equip("collection",c.id)}};label(content,"EQUIPMENT",14,accent,true);for(i in FactoryCatalog.items.filter{!FactoryCatalog.owned(a,it.id)}){val box=card(i.title,"${i.slot} · catalog ${lm(i.price)} LM");button(box,"Get server quote",fresh){purchase("item",i.id,i.title)}}}
            "Avatar"->{label(content,"EQUIPPED",14,accent,true);button(content,if(showAvatar)"Hide 3D preview" else "Open 3D preview"){showAvatar=!showAvatar;render()};if(showAvatar){val outfit=factoryOutfit(a);content.addView(ComposeView(this).apply{setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow);setContent{MaterialTheme(colorScheme=darkColorScheme()){AvatarMeshPreview(outfit)}}},LinearLayout.LayoutParams(-1,-2))};for((slot,id) in a.equippedIds.toSortedMap())card(slot,FactoryCatalog.items.first{it.id==id}.title);label(content,"OWNED ITEMS",14,accent,true);for(i in FactoryCatalog.items.filter{FactoryCatalog.owned(a,it.id)}){val box=card(i.title,i.slot);if(a.equippedIds[i.slot]!=i.id)button(box,"Equip",fresh){equip("item",i.id)}}}
            "Workers"->{val w=v?.worker;if(w==null)card("Contract unavailable","Refresh to retrieve current worker state.")else{val box=card(w.tier?.uppercase()?:"No active contract","${w.status?:"Available"} · ${w.processed}/${w.slots} intervals · ${lm(w.earnedUnits)} / ${lm(w.baseUnits)} LM");if(w.slots>0)progress(box,w.processed,w.slots);for(o in offers){val offer=card(o.tier.uppercase(),"${lm(o.priceUnits)} LM · up to ${lm(o.baseUnits)} LM · ${o.durationMs/60000} min");button(offer,"Hire",fresh&&(w.status==null||w.status=="COMPLETED")){hire(o)}};card("Daily eligibility","Paid workers require a verified manual Bronze medal. The server enforces eligibility; no automatic credits.")}}
        }
        if(busy)buttons.forEach{it.isEnabled=false}
    }
    private fun isDescendant(b:Button,parent:LinearLayout):Boolean{var p=b.parent;while(p!=null){if(p===parent)return true;p=p.parent};return false}
    private fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()
    private fun lm(n:Long)=String.format(Locale.US,"%.2f",n/100.0)
    private fun column()=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
    private fun label(parent:LinearLayout,s:String,size:Int,color:Int,bold:Boolean=false)=TextView(this).apply{text=s;textSize=size.toFloat();setTextColor(color);if(bold)setTypeface(null,Typeface.BOLD);setPadding(0,dp(5),0,dp(5));parent.addView(this)}
    private fun field(h:String,secret:Boolean=false)=EditText(this).apply{hint=h;setTextColor(Color.WHITE);setHintTextColor(muted);isSaveEnabled=false;inputType=if(secret)InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_CLASS_TEXT;root.addView(this)}
    private fun button(parent:LinearLayout,s:String,enabled:Boolean=true,action:()->Unit)=Button(this).apply{text=s;isAllCaps=false;isEnabled=enabled&&!busy;setOnClickListener{if(!busy&&allowed())action()};parent.addView(this);buttons.add(this)}
    private fun card(title:String,body:String)=column().apply{background=GradientDrawable().apply{setColor(panel);cornerRadius=dp(12).toFloat()};setPadding(dp(14),dp(10),dp(14),dp(10));content.addView(this,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(8)});label(this,title,19,Color.WHITE,true);label(this,body,14,muted)}
    private fun progress(parent:LinearLayout,n:Int,total:Int){parent.addView(ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply{max=total;progress=n;progressTintList=android.content.res.ColorStateList.valueOf(accent)})}
    override fun onResume(){super.onResume();if(!allowed()){finish();return};if(::content.isInitialized){fresh=false;render()}}
    override fun onDestroy(){io.shutdownNow();tokens?.logout();super.onDestroy()}
}
