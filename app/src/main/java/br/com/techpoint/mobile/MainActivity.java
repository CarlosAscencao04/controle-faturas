package br.com.techpoint.mobile;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.app.NotificationManager;
import android.os.Build;
import android.os.BatteryManager;
import android.os.PowerManager;
import android.os.SystemClock;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.location.LocationManager;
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
    private TextView journeyStatus, mobileStatus;
    private long retryHomeAt; private int homeFailures, pendingFailures; private long pendingRetryAt; private boolean autoRetryHome; private volatile boolean mapPage;
    private static final String MAP=ORIGIN+"/mobile/inteligencia/";
    private final Handler journeyUi=new Handler(Looper.getMainLooper());
    private boolean syncingPending=false; private long lastAutoSync=0;
    private AlertDialog offlineDialog;
    private void offlineMark(){if(!foreground||!JourneyService.markAllowed()){toast("Inicie a jornada autorizada e aguarde a janela profissional");return;}if(!granted(Manifest.permission.CAMERA)){requestPermissions(new String[]{Manifest.permission.CAMERA},42);toast("Autorize a câmera e toque novamente");return;}signal("hidden");offlineDialog=OfflineCapture.open(this,()->{if(foreground)signal("shown");});}

    private final Runnable journeyRefresh=new Runnable(){public void run(){if(mobileStatus!=null)mobileStatus.setText("Bateria "+batteryLabel()+" · "+MobileDiagnostics.summary());if(foreground&&autoRetryHome&&error.getVisibility()==View.VISIBLE&&SystemClock.elapsedRealtime()>=retryHomeAt){autoRetryHome=false;openHome();}if(journeyStatus!=null){journeyStatus.setText(JourneyService.status+"\n"+JourneyService.dashboard());boolean active=JourneyService.running;String u=web==null?null:web.getUrl();journeyBar.setVisibility(active||(u!=null&&u.equals(HOME)&&error.getVisibility()!=View.VISIBLE)?View.VISIBLE:View.GONE);}if(foreground&&!JourneyService.running&&!syncingPending&&web!=null&&HOME.equals(web.getUrl())&&error.getVisibility()!=View.VISIBLE&&SystemClock.elapsedRealtime()>=pendingRetryAt&&SystemClock.elapsedRealtime()-lastAutoSync>=15000){lastAutoSync=android.os.SystemClock.elapsedRealtime();autoPending();}journeyUi.postDelayed(this,1000);}};
    private void command(String action){if(JourneyService.running)startService(new Intent(this,JourneyService.class).setAction(action));}
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    private void startJourney(){
        if(JourneyService.running){toast("Jornada já iniciada");return;}
        if(syncingPending||!foreground||web==null||!HOME.equals(web.getUrl())){toast("Entre como técnico antes de iniciar");return;}
        if(!granted(Manifest.permission.ACCESS_FINE_LOCATION)||(Build.VERSION.SDK_INT>=33&&!granted(Manifest.permission.POST_NOTIFICATIONS))){java.util.ArrayList<String> p=new java.util.ArrayList<>();if(!granted(Manifest.permission.ACCESS_FINE_LOCATION)){p.add(Manifest.permission.ACCESS_FINE_LOCATION);p.add(Manifest.permission.ACCESS_COARSE_LOCATION);}if(Build.VERSION.SDK_INT>=33&&!granted(Manifest.permission.POST_NOTIFICATIONS))p.add(Manifest.permission.POST_NOTIFICATIONS);requestPermissions(p.toArray(new String[0]),41);toast("Após autorizar, toque em Iniciar novamente");return;}
        if(!getSystemService(NotificationManager.class).areNotificationsEnabled()){toast("Habilite as notificações do TECHPOINT para iniciar");return;}
        new AlertDialog.Builder(this).setTitle("Autorizar jornada profissional").setMessage("O GPS será coletado somente nas janelas de expediente cadastradas, inclusive com a tela bloqueada. O almoço e as pausas pessoais suspendem a coleta. O aplicativo informa o estado por notificação. Você pode pausar ou encerrar a qualquer momento. Sem conexão, os registros autorizados são protegidos neste aparelho por tempo limitado; após 15 minutos sem renovar a autorização, a coleta para. O expediente termina automaticamente. Não há coleta pessoal.").setNegativeButton("Cancelar",null).setPositiveButton("Autorizar e iniciar",(d,w)->{if(syncingPending||JourneyService.running||!foreground||!HOME.equals(web.getUrl())){toast("Aguarde a sincronização e tente novamente");return;}String cookie=CookieManager.getInstance().getCookie(ORIGIN);if(cookie==null||cookie.isEmpty()){toast("Entre no sistema primeiro");return;}try{startForegroundService(new Intent(this,JourneyService.class).setAction(JourneyService.START).putExtra("cookie",cookie));}catch(Exception e){toast("Android não autorizou o serviço; abra o app e confira permissões");}}).show();
    }
    private void autoPending(){
        java.io.File[] pendingFiles=getNoBackupFilesDir().listFiles((dir,n)->(n.matches("mark25_[0-9]+_.*\\.bin")||n.matches("jornada24_[0-9]+\\.bin")));
        if(pendingFiles==null||pendingFiles.length==0)return;
        syncingPending=true;String cookie=CookieManager.getInstance().getCookie(ORIGIN);
        new Thread(()->{try{JSONObject b=JourneyTransport.bootstrap(cookie);int person=b.getInt("tech");JourneyStore store=new JourneyStore(this,person);JSONObject prev=store.read();if(prev!=null)JourneyService.flushOrRetain(this,person,store,prev);OfflineMarks.flush(this,person);runOnUiThread(()->{pendingFailures=0;pendingRetryAt=0;});}catch(Exception ignored){runOnUiThread(()->pendingRetryAt=SystemClock.elapsedRealtime()+MobilePolicy.retryMillis(++pendingFailures));}finally{runOnUiThread(()->syncingPending=false);}}).start();
    }
    private void pending(boolean discard){
        if(JourneyService.running||syncingPending||!foreground||web==null||!HOME.equals(web.getUrl())){toast("Encerre a jornada e entre como técnico antes de sincronizar");return;}
        if(discard){toast("A exclusão manual de pendências foi desabilitada nesta correção.");return;}
        syncingPending=true;String cookie=CookieManager.getInstance().getCookie(ORIGIN);
        new Thread(()->{String result;try{
            JSONObject b=JourneyTransport.bootstrap(cookie);int person=b.getInt("tech");JourneyStore store=new JourneyStore(this,person);JSONObject old=store.read();
            if(old!=null)JourneyService.flushOrRetain(this,person,store,old);
            int marks=OfflineMarks.flush(this,person);
            result="Sincronização concluída · marcações enviadas: "+marks+" · filas GPS protegidas: "+JourneyStore.heldCount(this,person)+" · marcações protegidas: "+OfflineMarks.heldCount(this,person)+". Arquivos protegidos aguardam procedimento de conferência; não foram enviados.";
        }catch(Exception e){result="Pendências preservadas. "+(e instanceof JourneyTransport.HttpError?e.getMessage():"Não foi possível processar a fila.");}
        final String text=result;runOnUiThread(()->{syncingPending=false;new AlertDialog.Builder(this).setTitle("Pendências · V2.6.7").setMessage(text).setPositiveButton("OK",null).show();});}).start();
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
        LinearLayout outer=new LinearLayout(this);outer.setOrientation(LinearLayout.VERTICAL);journeyBar=new LinearLayout(this);journeyBar.setOrientation(LinearLayout.VERTICAL);journeyBar.setPadding(8,4,8,4);journeyBar.setBackgroundColor(Color.rgb(230,237,239));journeyStatus=new TextView(this);journeyStatus.setTextColor(Color.rgb(32,43,57));journeyBar.addView(journeyStatus);LinearLayout actions=new LinearLayout(this);addJourneyButton(actions,"Iniciar",()->startJourney());addJourneyButton(actions,"Pausar",()->command(JourneyService.PAUSE));addJourneyButton(actions,"Retomar",()->command(JourneyService.RESUME));addJourneyButton(actions,"Encerrar",()->command(JourneyService.STOP));journeyBar.addView(actions);LinearLayout pendingRow=new LinearLayout(this);addJourneyButton(pendingRow,"Sincronizar pendências",()->pending(false));journeyBar.addView(pendingRow);LinearLayout offlineRow=new LinearLayout(this);addJourneyButton(offlineRow,"Registrar ponto offline",()->offlineMark());journeyBar.addView(offlineRow);journeyBar.setVisibility(View.GONE);outer.addView(journeyBar);outer.addView(root,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout top=new LinearLayout(this);top.setOrientation(LinearLayout.VERTICAL);top.setPadding(16,10,16,8);top.setBackgroundColor(Color.rgb(32,43,57));TextView brand=new TextView(this);brand.setText("TECHPOINT  /  MOBILE INTELLIGENCE");brand.setTextColor(Color.WHITE);brand.setTextSize(16);top.addView(brand);mobileStatus=new TextView(this);mobileStatus.setTextColor(Color.rgb(160,217,198));mobileStatus.setTextSize(12);top.addView(mobileStatus);LinearLayout nav=new LinearLayout(this);addJourneyButton(nav,"Início",()->openHome());addJourneyButton(nav,"Mapa / histórico",()->{autoRetryHome=false;error.setVisibility(View.GONE);web.setVisibility(View.VISIBLE);web.loadUrl(MAP);});addJourneyButton(nav,"Diagnóstico",()->diagnostics());top.addView(nav);outer.addView(top,0);
        outer.setOnApplyWindowInsetsListener((v,insets)->{if(Build.VERSION.SDK_INT>=30){android.graphics.Insets z=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.ime());v.setPadding(z.left,z.top,z.right,z.bottom);}else v.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());return insets;});root.setOnApplyWindowInsetsListener(null);setContentView(outer);journeyUi.post(journeyRefresh);
        WebView.setWebContentsDebuggingEnabled(false);
        WebSettings s=web.getSettings();s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);s.setGeolocationEnabled(true);s.setAllowFileAccess(false);s.setAllowContentAccess(false);s.setJavaScriptCanOpenWindowsAutomatically(false);s.setSupportMultipleWindows(false);s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);s.setCacheMode(WebSettings.LOAD_DEFAULT);s.setUserAgentString(s.getUserAgentString()+" TECHPOINT-Mobile/2.6.7");s.setMediaPlaybackRequiresUserGesture(false);s.setSaveFormData(false);
        CookieManager.getInstance().setAcceptCookie(true);CookieManager.getInstance().setAcceptThirdPartyCookies(web,false);
        web.setWebViewClient(new WebViewClient(){
            @Override public void onPageStarted(WebView v,String url,android.graphics.Bitmap icon){Uri u=Uri.parse(url);mapPage=sameOrigin(u)&&"/mobile/inteligencia/".equals(u.getPath());if(sameOrigin(u)&&("/mobile/login/".equals(u.getPath())||"/mobile/logout/".equals(u.getPath())))command(JourneyService.STOP);super.onPageStarted(v,url,icon);}
            @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){if(r.isForMainFrame()&&r.hasGesture()&&mapPage){if("geo".equals(r.getUrl().getScheme())){navigate(r.getUrl());return true;}if("https://www.openstreetmap.org/copyright".equals(r.getUrl().toString())){try{startActivity(new Intent(Intent.ACTION_VIEW,r.getUrl()));}catch(Exception ignored){}return true;}}return !pageAllowed(r.getUrl());}
            @Override public boolean shouldOverrideUrlLoading(WebView v,String url){return !pageAllowed(Uri.parse(url));}
            @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest r){if(sameOrigin(r.getUrl()))return null;if(mapPage&&!r.isForMainFrame()&&"GET".equals(r.getMethod())&&tileAllowed(r.getUrl()))return null;String scheme=r.getUrl().getScheme();if("data".equals(scheme)||"blob".equals(scheme))return null;return new WebResourceResponse("text/plain","UTF-8",403,"Blocked",java.util.Collections.emptyMap(),new ByteArrayInputStream(new byte[0]));}
            @Override public void onReceivedSslError(WebView v,SslErrorHandler h,SslError e){h.cancel();if(e.getUrl()==null||!sameOrigin(Uri.parse(e.getUrl())))return;autoRetryHome=false;MobileDiagnostics.ssl();runOnUiThread(()->showError("Certificado não reconhecido ou inválido. Confira a CA pública e o IP do servidor. Não prossiga com certificado inválido."));}
            @Override public void onReceivedError(WebView v,WebResourceRequest r,WebResourceError e){if(r.isForMainFrame()){autoRetryHome="GET".equals(r.getMethod())&&HOME.equals(r.getUrl().toString())&&e.getErrorCode()!=ERROR_FAILED_SSL_HANDSHAKE;retryHomeAt=SystemClock.elapsedRealtime()+MobilePolicy.retryMillis(++homeFailures);showError("Não foi possível conectar ao servidor autorizado. Verifique Wi-Fi, HTTPS e endereço. Nenhuma marcação é confirmada sem resposta do servidor.");}}
            @Override public void onPageFinished(WebView v,String url){if(error.getVisibility()!=View.VISIBLE){homeFailures=0;autoRetryHome=false;}super.onPageFinished(v,url);}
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
    private void openHome(){autoRetryHome=false;error.setVisibility(View.GONE);web.setVisibility(View.VISIBLE);web.loadUrl(HOME);}
    private boolean tileAllowed(Uri u){return "https".equals(u.getScheme())&&"tile.openstreetmap.org".equals(u.getHost())&&(u.getPort()==-1||u.getPort()==443)&&u.getUserInfo()==null&&u.getQuery()==null&&u.getPath()!=null&&u.getPath().matches("/[0-9]{1,2}/[0-9]+/[0-9]+\\.png");}
    private int battery(){return getSystemService(BatteryManager.class).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);}
    private String batteryLabel(){int b=battery();return b>=0&&b<=100?b+"%":"indisponível";}
    private String yes(boolean b){return b?"Sim":"Não";}
    private String report(){ConnectivityManager cm=getSystemService(ConnectivityManager.class);NetworkCapabilities nc=cm.getNetworkCapabilities(cm.getActiveNetwork());boolean network=nc!=null;LocationManager lm=getSystemService(LocationManager.class);boolean gps=Build.VERSION.SDK_INT>=28?lm.isLocationEnabled():lm.isProviderEnabled(LocationManager.GPS_PROVIDER);return "TECHPOINT 2.6.7 · Android "+Build.VERSION.SDK_INT+"\nAmbiente: corporativo autorizado\n"+MobileDiagnostics.report()+"\nRede ativa: "+yes(network)+"\nBateria: "+batteryLabel()+"\nLocalização ligada: "+yes(gps)+"\nGPS preciso autorizado: "+yes(granted(Manifest.permission.ACCESS_FINE_LOCATION))+"\nCâmera autorizada: "+yes(granted(Manifest.permission.CAMERA))+"\nNotificações: "+yes(getSystemService(NotificationManager.class).areNotificationsEnabled())+"\nSem restrição de bateria: "+yes(getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName()))+"\nServiço de jornada ativo: "+yes(JourneyService.running)+"\n"+JourneyService.dashboard();}
    private void diagnostics(){new AlertDialog.Builder(this).setTitle("Saúde do dispositivo").setMessage(report()+"\n\nO Sandbox é separado: não envia filas nem credenciais deste aplicativo.").setPositiveButton("Testar servidor",(d,w)->probe()).setNeutralButton("Exportar",(d,w)->{Intent share=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,report());startActivity(Intent.createChooser(share,"Compartilhar diagnóstico sem dados pessoais"));}).setNegativeButton("Ambientes",(d,w)->environments()).show();}
    private void probe(){String cookie=CookieManager.getInstance().getCookie(ORIGIN);new Thread(()->{try{JourneyTransport.bootstrap(cookie);}catch(Exception ignored){}runOnUiThread(()->{if(foreground&&!isFinishing())diagnostics();});}).start();}
    private void environments(){new AlertDialog.Builder(this).setTitle("Ambientes autorizados").setItems(new String[]{"Corporativo · servidor local","Sandbox · abrir navegador separado (somente demonstração)"},(d,i)->{if(i==0)openHome();else if(JourneyService.running)toast("Encerre a jornada antes de abrir o Sandbox");else try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://techpoint-cloud-sandbox.onrender.com/")));}catch(Exception e){toast("Navegador indisponível");}}).show();}
    private void navigate(Uri u){String raw=u.toString();if(!raw.matches("geo:-?[0-9]{1,3}(\\.[0-9]+)?,-?[0-9]{1,3}(\\.[0-9]+)?"))return;String[] xy=raw.substring(4).split(",");if(Math.abs(Double.parseDouble(xy[0]))>90||Math.abs(Double.parseDouble(xy[1]))>180)return;new AlertDialog.Builder(this).setTitle("Abrir navegação externa?").setMessage("O aplicativo de navegação escolhido receberá as coordenadas do destino. Nenhuma rota ou localização será transmitida pelo TECHPOINT.").setNegativeButton("Cancelar",null).setPositiveButton("Abrir",(d,w)->{try{startActivity(Intent.createChooser(new Intent(Intent.ACTION_VIEW,u),"Navegar até o cliente"));}catch(Exception e){toast("Nenhum aplicativo de navegação disponível");}}).show();}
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
