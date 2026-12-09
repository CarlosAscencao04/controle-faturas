package br.com.techpoint.mobile;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.app.NotificationManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import org.json.JSONObject;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Bundle;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.webkit.*;
import android.widget.*;
import java.io.ByteArrayInputStream;
import java.util.Arrays;

/** Foreground-only client. Authentication and validation stay in Django. */
public final class MainActivity extends Activity {
    private static final String HOST="192.168.114.207";
    private static final int PORT=8001;
    private static final String ORIGIN="https://"+HOST+":"+PORT;
    private static final String HOME=ORIGIN+"/mobile/";
    private static final int CAMERA=31, LOCATION=32;
    private WebView web;
    private LinearLayout journeyBar;
    private TextView journeyStatus;
    private final Handler journeyUi=new Handler(Looper.getMainLooper());
    private boolean syncingPending=false; private long lastAutoSync=0;
    private AlertDialog offlineDialog;
    private void offlineMark(){if(!foreground||!JourneyService.markAllowed()){toast("Inicie a jornada autorizada e aguarde a janela profissional");return;}if(!granted(Manifest.permission.CAMERA)){requestPermissions(new String[]{Manifest.permission.CAMERA},42);toast("Autorize a câmera e toque novamente");return;}signal("hidden");offlineDialog=OfflineCapture.open(this,()->{if(foreground)signal("shown");});}

    private final Runnable journeyRefresh=new Runnable(){public void run(){if(journeyStatus!=null){journeyStatus.setText(JourneyService.status);boolean active=JourneyService.running;String u=web==null?null:web.getUrl();journeyBar.setVisibility(active||(u!=null&&u.equals(HOME)&&error.getVisibility()!=View.VISIBLE)?View.VISIBLE:View.GONE);}if(foreground&&!JourneyService.running&&!syncingPending&&web!=null&&HOME.equals(web.getUrl())&&error.getVisibility()!=View.VISIBLE&&android.os.SystemClock.elapsedRealtime()-lastAutoSync>=60000){lastAutoSync=android.os.SystemClock.elapsedRealtime();autoPending();}journeyUi.postDelayed(this,1000);}};
    private void command(String action){if(JourneyService.running)startService(new Intent(this,JourneyService.class).setAction(action));}
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    private void startJourney(){
        if(JourneyService.running){toast("Jornada já iniciada");return;}
        if(syncingPending||!foreground||web==null||!HOME.equals(web.getUrl())){toast("Entre como técnico antes de iniciar");return;}
        if(!granted(Manifest.permission.ACCESS_FINE_LOCATION)||(Build.VERSION.SDK_INT>=33&&!granted(Manifest.permission.POST_NOTIFICATIONS))){java.util.ArrayList<String> p=new java.util.ArrayList<>();if(!granted(Manifest.permission.ACCESS_FINE_LOCATION)){p.add(Manifest.permission.ACCESS_FINE_LOCATION);p.add(Manifest.permission.ACCESS_COARSE_LOCATION);}if(Build.VERSION.SDK_INT>=33&&!granted(Manifest.permission.POST_NOTIFICATIONS))p.add(Manifest.permission.POST_NOTIFICATIONS);requestPermissions(p.toArray(new String[0]),41);toast("Após autorizar, toque em Iniciar novamente");return;}
        if(!getSystemService(NotificationManager.class).areNotificationsEnabled()){toast("Habilite as notificações do TECHPOINT para iniciar");return;}
        new AlertDialog.Builder(this).setTitle("Autorizar jornada profissional").setMessage("O GPS será coletado somente nas janelas de expediente cadastradas, inclusive com a tela bloqueada. O almoço e as pausas pessoais suspendem a coleta. O aplicativo informa o estado por notificação. Você pode pausar ou encerrar a qualquer momento. Sem conexão, os registros autorizados são protegidos neste aparelho por tempo limitado; após 15 minutos sem renovar a autorização, a coleta para. O expediente termina automaticamente. Não há coleta pessoal.").setNegativeButton("Cancelar",null).setPositiveButton("Autorizar e iniciar",(d,w)->{if(!foreground||!HOME.equals(web.getUrl()))return;String cookie=CookieManager.getInstance().getCookie(ORIGIN);if(cookie==null||cookie.isEmpty()){toast("Entre no sistema primeiro");return;}try{startForegroundService(new Intent(this,JourneyService.class).setAction(JourneyService.START).putExtra("cookie",cookie));}catch(Exception e){toast("Android não autorizou o serviço; abra o app e confira permissões");}}).show();
    }
    private void autoPending(){
        java.io.File[] pendingFiles=getNoBackupFilesDir().listFiles((dir,n)->(n.startsWith("mark25_")||n.startsWith("jornada24_"))&&n.endsWith(".bin"));
        if(pendingFiles==null||pendingFiles.length==0)return;
        syncingPending=true;String cookie=CookieManager.getInstance().getCookie(ORIGIN);
        new Thread(()->{try{JSONObject b=JourneyTransport.bootstrap(cookie);int person=b.getInt("tech");JourneyStore store=new JourneyStore(this,person);JSONObject prev=store.read();if(prev!=null)JourneyService.flushPrevious(store,prev);OfflineMarks.flush(this,person);}catch(Exception ignored){}finally{runOnUiThread(()->syncingPending=false);}}).start();
    }
    private void pending(boolean discard){
        if(JourneyService.running||syncingPending||!foreground||web==null||!HOME.equals(web.getUrl())){toast("Encerre a jornada e entre como técnico antes de sincronizar");return;}
        Runnable task=()->{syncingPending=true;String cookie=CookieManager.getInstance().getCookie(ORIGIN);new Thread(()->{String result;try{JSONObject b=JourneyTransport.bootstrap(cookie);JourneyStore store=new JourneyStore(this,b.getInt("tech"));if(discard){store.clear();result="Pendências locais descartadas por sua solicitação. Registros no servidor não foram apagados.";}else{JSONObject old=store.read();if(old==null)result="Nenhuma pendência local";else{JourneyService.flushPrevious(store,old);result="Pendências processadas; confira as recusas na gestão.";}int marks=OfflineMarks.flush(this,b.getInt("tech"));result+=" · marcações offline enviadas: "+marks;}}catch(Exception e){result="Não foi possível processar as pendências. Se a autorização expirou ou foi revogada, solicite conferência à gestão antes de descartar.";}final String text=result;runOnUiThread(()->{syncingPending=false;toast(text);});}).start();};
        if(discard)new AlertDialog.Builder(this).setTitle("Descartar fila não transmitida?").setMessage("Use somente após conferir com a gestão. Os eventos locais não sincronizados serão perdidos; os registros no servidor não serão alterados.").setNegativeButton("Cancelar",null).setPositiveButton("Descartar",(a,b)->task.run()).show();else task.run();
    }
    private void addJourneyButton(LinearLayout line,String title,Runnable fn){Button b=new Button(this);b.setText(title);b.setTextSize(12);b.setAllCaps(false);b.setOnClickListener(v->fn.run());line.addView(b,new LinearLayout.LayoutParams(0,-2,1));}

    private LinearLayout error;
    private TextView message;
    private boolean foreground=false;
    private PermissionRequest cameraRequest;
    private GeolocationPermissions.Callback geoCallback;
    private String geoOrigin;
    private boolean granted(String permission){return checkSelfPermission(permission)==PackageManager.PERMISSION_GRANTED;}
    private boolean sameOrigin(Uri u){return u!=null && "https".equals(u.getScheme()) && HOST.equals(u.getHost()) && u.getPort()==PORT && u.getUserInfo()==null;}
    private boolean pageAllowed(Uri u){if(!sameOrigin(u))return false;String p=u.getPath();return p!=null&&(p.startsWith("/mobile/")||p.equals("/diagnostico-dispositivo/")||p.equals("/diagnostico-dispositivo"));}
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_SECURE,WindowManager.LayoutParams.FLAG_SECURE);
        FrameLayout root=new FrameLayout(this);
        root.setBackgroundColor(Color.rgb(244,246,248));
        root.setOnApplyWindowInsetsListener((v,insets)->{
            if(android.os.Build.VERSION.SDK_INT>=30){android.graphics.Insets i=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.ime());v.setPadding(i.left,i.top,i.right,i.bottom);}else{v.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());}return insets;
        });
        web=new WebView(this);root.addView(web,new FrameLayout.LayoutParams(-1,-1));
        error=new LinearLayout(this);error.setOrientation(LinearLayout.VERTICAL);error.setPadding(40,56,40,40);error.setBackgroundColor(Color.rgb(244,246,248));
        TextView title=new TextView(this);title.setText("TECHPOINT · Mobile");title.setTextSize(24);title.setTextColor(Color.rgb(32,43,57));error.addView(title);
        message=new TextView(this);message.setTextSize(16);message.setPadding(0,24,0,24);error.addView(message);
        Button retry=new Button(this);retry.setText("Tentar novamente");retry.setOnClickListener(v->openHome());error.addView(retry);
        error.setVisibility(View.GONE);root.addView(error,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout outer=new LinearLayout(this);outer.setOrientation(LinearLayout.VERTICAL);journeyBar=new LinearLayout(this);journeyBar.setOrientation(LinearLayout.VERTICAL);journeyBar.setPadding(8,4,8,4);journeyBar.setBackgroundColor(Color.rgb(230,237,239));journeyStatus=new TextView(this);journeyStatus.setTextColor(Color.rgb(32,43,57));journeyBar.addView(journeyStatus);LinearLayout actions=new LinearLayout(this);addJourneyButton(actions,"Iniciar",()->startJourney());addJourneyButton(actions,"Pausar",()->command(JourneyService.PAUSE));addJourneyButton(actions,"Retomar",()->command(JourneyService.RESUME));addJourneyButton(actions,"Encerrar",()->command(JourneyService.STOP));journeyBar.addView(actions);LinearLayout pendingRow=new LinearLayout(this);addJourneyButton(pendingRow,"Sincronizar pendências",()->pending(false));addJourneyButton(pendingRow,"Descartar fila",()->pending(true));journeyBar.addView(pendingRow);LinearLayout offlineRow=new LinearLayout(this);addJourneyButton(offlineRow,"Registrar ponto offline",()->offlineMark());journeyBar.addView(offlineRow);journeyBar.setVisibility(View.GONE);outer.addView(journeyBar);outer.addView(root,new LinearLayout.LayoutParams(-1,0,1));
        outer.setOnApplyWindowInsetsListener((v,insets)->{if(Build.VERSION.SDK_INT>=30){android.graphics.Insets z=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.ime());v.setPadding(z.left,z.top,z.right,z.bottom);}else v.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());return insets;});root.setOnApplyWindowInsetsListener(null);setContentView(outer);journeyUi.post(journeyRefresh);
        WebView.setWebContentsDebuggingEnabled(false);
        WebSettings s=web.getSettings();s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);s.setGeolocationEnabled(true);s.setAllowFileAccess(false);s.setAllowContentAccess(false);s.setJavaScriptCanOpenWindowsAutomatically(false);s.setSupportMultipleWindows(false);s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);s.setCacheMode(WebSettings.LOAD_NO_CACHE);s.setMediaPlaybackRequiresUserGesture(false);s.setSaveFormData(false);
        CookieManager.getInstance().setAcceptCookie(true);CookieManager.getInstance().setAcceptThirdPartyCookies(web,false);
        web.setWebViewClient(new WebViewClient(){
            @Override public void onPageStarted(WebView v,String url,android.graphics.Bitmap icon){Uri u=Uri.parse(url);if(sameOrigin(u)&&("/mobile/login/".equals(u.getPath())||"/mobile/logout/".equals(u.getPath())))command(JourneyService.STOP);super.onPageStarted(v,url,icon);}
            @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){return !pageAllowed(r.getUrl());}
            @Override public boolean shouldOverrideUrlLoading(WebView v,String url){return !pageAllowed(Uri.parse(url));}
            @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest r){if(sameOrigin(r.getUrl()))return null;String scheme=r.getUrl().getScheme();if("data".equals(scheme)||"blob".equals(scheme))return null;return new WebResourceResponse("text/plain","UTF-8",403,"Blocked",java.util.Collections.emptyMap(),new ByteArrayInputStream(new byte[0]));}
            @Override public void onReceivedSslError(WebView v,SslErrorHandler h,SslError e){h.cancel();runOnUiThread(()->showError("Certificado não reconhecido ou inválido. Confira a CA pública e o IP do servidor. Não prossiga com certificado inválido."));}
            @Override public void onReceivedError(WebView v,WebResourceRequest r,WebResourceError e){if(r.isForMainFrame())showError("Não foi possível conectar ao servidor autorizado. Verifique Wi-Fi, HTTPS e endereço. Nenhuma marcação é confirmada sem resposta do servidor.");}
        });
        web.setWebChromeClient(new WebChromeClient(){
            @Override public void onPermissionRequest(PermissionRequest r){runOnUiThread(()->{
                if(!foreground||!sameOrigin(r.getOrigin())||!pageAllowed(Uri.parse(web.getUrl()==null?"":web.getUrl()))||!Arrays.asList(r.getResources()).contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)){r.deny();return;}
                if(granted(Manifest.permission.CAMERA)){r.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE});return;}
                if(cameraRequest!=null||geoCallback!=null){r.deny();return;}cameraRequest=r;requestPermissions(new String[]{Manifest.permission.CAMERA},CAMERA);
            });}
            @Override public void onPermissionRequestCanceled(PermissionRequest r){if(cameraRequest==r)cameraRequest=null;}
            @Override public void onGeolocationPermissionsShowPrompt(String origin,GeolocationPermissions.Callback cb){
                if(!foreground||!sameOrigin(Uri.parse(origin))||!pageAllowed(Uri.parse(web.getUrl()==null?"":web.getUrl()))){cb.invoke(origin,false,false);return;}
                if(granted(Manifest.permission.ACCESS_FINE_LOCATION)){cb.invoke(origin,true,false);return;}
                if(cameraRequest!=null||geoCallback!=null){cb.invoke(origin,false,false);return;}geoCallback=cb;geoOrigin=origin;requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION},LOCATION);
            }
            @Override public void onGeolocationPermissionsHidePrompt(){geoCallback=null;geoOrigin=null;}
        });
        openHome();
    }
    private void openHome(){error.setVisibility(View.GONE);web.setVisibility(View.VISIBLE);web.loadUrl(HOME);}
    private void showError(String text){if(web==null)return;web.stopLoading();signal("hidden");web.setVisibility(View.INVISIBLE);message.setText(text);error.setVisibility(View.VISIBLE);}
    private void signal(String kind){if(web!=null)web.evaluateJavascript("window.dispatchEvent(new Event('techpoint:native-"+kind+"'))",null);}
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results){super.onRequestPermissionsResult(code,permissions,results);
        if(code==CAMERA&&cameraRequest!=null){PermissionRequest r=cameraRequest;cameraRequest=null;if(foreground&&sameOrigin(r.getOrigin())&&granted(Manifest.permission.CAMERA))r.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE});else r.deny();}
        if(code==LOCATION&&geoCallback!=null){GeolocationPermissions.Callback cb=geoCallback;String origin=geoOrigin;geoCallback=null;geoOrigin=null;cb.invoke(origin,foreground&&sameOrigin(Uri.parse(origin))&&granted(Manifest.permission.ACCESS_FINE_LOCATION),false);}
    }
    @Override protected void onStart(){super.onStart();foreground=true;if(web!=null){web.onResume();signal("shown");}}
    @Override protected void onPause(){if(offlineDialog!=null){offlineDialog.dismiss();offlineDialog=null;}super.onPause();}
    @Override protected void onStop(){foreground=false;if(offlineDialog!=null){offlineDialog.dismiss();offlineDialog=null;}signal("hidden");if(cameraRequest!=null){cameraRequest.deny();cameraRequest=null;}if(geoCallback!=null){geoCallback.invoke(geoOrigin,false,false);geoCallback=null;geoOrigin=null;}if(web!=null)web.onPause();super.onStop();}
    @Override protected void onDestroy(){journeyUi.removeCallbacksAndMessages(null);if(web!=null){signal("hidden");web.stopLoading();web.destroy();web=null;}super.onDestroy();}
    @Override public void onBackPressed(){if(web!=null&&web.canGoBack()&&error.getVisibility()!=View.VISIBLE)web.goBack();else super.onBackPressed();}
}
