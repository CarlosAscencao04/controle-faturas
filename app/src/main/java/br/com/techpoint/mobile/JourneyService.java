package br.com.techpoint.mobile;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.location.*;
import android.os.*;
import org.json.*;
import java.util.*;
import java.util.concurrent.*;

/** Starts only from a visible, consenting technician. No auto restart or boot receiver. */
public final class JourneyService extends Service implements LocationListener {
    static final String START="journey.start", PAUSE="journey.pause", RESUME="journey.resume", STOP="journey.stop";
    static final String CHANNEL="techpoint_jornada24";static final int NOTE=2401;
    static volatile boolean running=false;
    static JourneyService current;
    private Location lastGood; private Float observedAccuracy; private int failures; private String healthState="waiting";
    static boolean markAllowed(){return current!=null&&current.canCollect()&&!current.destroyed;}
    static String saveOffline(String kind,String site,String unit,String report,String photo)throws Exception{
        JourneyService x=current;if(x==null||!x.canCollect()||x.destroyed)throw new IllegalStateException("Fora da jornada autorizada");
        long t=x.now();JSONObject mark=new JSONObject().put("id",UUID.randomUUID().toString()).put("at",t).put("deviceAt",java.time.Instant.now().toString()).put("kind",kind).put("site",site).put("unit",unit).put("report",report).put("photo",photo);
        Location g=x.lastGood;long age=g==null?Long.MAX_VALUE:SystemClock.elapsedRealtime()-g.getElapsedRealtimeNanos()/1000000L;
        if(g!=null&&g.getAccuracy()<=x.markAccuracy&&age>=0&&age<=10000&&x.inWindow(t-age))mark.put("gps",new JSONObject().put("lat",g.getLatitude()).put("lng",g.getLongitude()).put("accuracy",g.getAccuracy()).put("mock",false));
        OfflineMarks.add(x,x.tech,x.token,mark);x.lastSync=0;return mark.getString("id");
    }
    private JSONObject health(){if(!canCollect())return null;try{int b=getSystemService(BatteryManager.class).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);return new JSONObject().put("battery",b).put("accuracy",observedAccuracy==null?JSONObject.NULL:observedAccuracy).put("pending",Math.min(4010,queue.length()+OfflineMarks.count(this,tech))).put("failures",Math.min(failures,100000)).put("state",healthState);}catch(Exception e){return null;}}
    static volatile String status="Jornada desligada";
    private final Handler h=new Handler(Looper.getMainLooper());
    private final ExecutorService net=Executors.newSingleThreadExecutor();
    private LocationManager location;private NotificationManager nm;
    private boolean ready,paused,ending,inflight,listening,destroyed;private long anchor,anchorElapsed,lease,expires,uploadUntil,lastSync,lastEvent,guard=2000;
    private long nextCapture, retryAt, markRetryAt; private int markRetryFailures; private int retryFailures; private boolean moving=true; private Location candidate; private long acquisitionStarted;
    private long freshAge(){return Math.max(10000L,Math.min(30000L,interval*500L));}
    private long syncCadence(){return Math.min(30,interval)*1000L;}
    private int battery(){return getSystemService(BatteryManager.class).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);}
    private long captureCadence(){return MobilePolicy.captureSeconds(interval,moving,battery())*1000L;}
    static String dashboard(){JourneyService x=current; if(x==null||!x.ready||x.destroyed)return "Sem jornada ativa"; return "GPS: "+(x.canCollect()?(x.observedAccuracy==null?"aguardando":Math.round(x.observedAccuracy)+" m"):"suspenso")+" · Fila GPS: "+x.queue.length()+" · Captura: "+(x.canCollect()?x.captureCadence()/1000+" s":"desligada");}
    private int interval=15,tech,journeyAccuracy=50,markAccuracy=50; private String providerInfo="";private final Map<String,String> providerObservations=new LinkedHashMap<>();private String token="";private JSONArray windows=new JSONArray(),queue=new JSONArray();private JourneyStore store;
    private final Runnable tick=new Runnable(){public void run(){if(!destroyed){pulse();h.postDelayed(this,1000);}}};
    private long now(){return anchor+Math.max(0,SystemClock.elapsedRealtime()-anchorElapsed);}
    private boolean inWindow(long t){for(int i=0;i<windows.length();i++){JSONArray w=windows.optJSONArray(i);if(w!=null&&t-guard>=w.optLong(0)&&t+guard<w.optLong(1))return true;}return false;}
    private boolean permissions(){return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED&&nm.areNotificationsEnabled()&&nm.getNotificationChannel(CHANNEL)!=null&&nm.getNotificationChannel(CHANNEL).getImportance()!=NotificationManager.IMPORTANCE_NONE;}
    private boolean canCollect(){return ready&&!ending&&!paused&&permissions()&&now()+guard<lease&&now()+guard<expires&&inWindow(now());}
    @Override public void onCreate(){super.onCreate();current=this;nm=getSystemService(NotificationManager.class);location=getSystemService(LocationManager.class);nm.createNotificationChannel(new NotificationChannel(CHANNEL,"TECHPOINT · Jornada profissional",NotificationManager.IMPORTANCE_LOW));}
    private PendingIntent action(String action,int id){return PendingIntent.getService(this,id,new Intent(this,JourneyService.class).setAction(action),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);}
    private Notification notification(String text){PendingIntent open=PendingIntent.getActivity(this,1,new Intent(this,MainActivity.class),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);Notification.Builder b=new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.ic_menu_mylocation).setContentTitle("TECHPOINT · Jornada profissional").setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text)).setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PRIVATE);if(ready&&!ending)b.addAction(new Notification.Action.Builder(null,paused?"Retomar":"Pausa pessoal",action(paused?RESUME:PAUSE,2)).build());b.addAction(new Notification.Action.Builder(null,"Encerrar",action(STOP,3)).build());return b.build();}
    private void announce(String text){if(!text.equals(status)){status=text;nm.notify(NOTE,notification(text));}}
    @Override public int onStartCommand(Intent i,int flags,int id){String a=i==null?null:i.getAction();
        if(START.equals(a)&&!running){
            running=true;status="Solicitando autorização ao servidor";
            try{if(Build.VERSION.SDK_INT>=29)startForeground(NOTE,notification(status),ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);else startForeground(NOTE,notification(status));}catch(Exception e){running=false;stopSelf();return START_NOT_STICKY;}
            if(!permissions()){shutdown("Permissões de GPS/notificação necessárias");return START_NOT_STICKY;}
            authorize(i.getStringExtra("cookie"));h.post(tick);
        }else if(running){if(PAUSE.equals(a))personalPause();else if(RESUME.equals(a))personalResume();else if(STOP.equals(a))finish("Jornada encerrada pelo técnico");}
        else stopSelf();return START_NOT_STICKY;
    }
    private void authorize(String cookie){inflight=true;net.execute(()->{try{
            JSONObject b=JourneyTransport.bootstrap(cookie);int person=b.getInt("tech");JourneyStore local=new JourneyStore(this,person);JSONObject previous=local.read();
            if(previous!=null){flushOrRetain(this,person,local,previous);}
            OfflineMarks.flush(this,person);
            final int held=JourneyStore.heldCount(this,person)+OfflineMarks.heldCount(this,person);
            long sent=SystemClock.elapsedRealtime();JSONObject grant=JourneyTransport.start(cookie,b);long received=SystemClock.elapsedRealtime();
            h.post(()->{if(destroyed)return;inflight=false;if(ending){shutdown("Autorização cancelada; sem coleta");return;}try{tech=person;store=local;token=grant.getString("token");queue=new JSONArray();applyGrant(grant,sent,received);ready=true;persist();announce("Monitoramento autorizado"+(held>0?" · "+held+" arquivo(s) anterior(es) protegido(s) para conferência":""));}catch(Exception e){shutdown("Não foi possível proteger a fila local");}});
        }catch(Exception e){h.post(()->{if(!destroyed){inflight=false;shutdown("Jornada não iniciada: "+safe(e));}});}});}
    private static String safe(Exception e){if(e instanceof JourneyTransport.HttpError)return e.getMessage();return "conexão, autorização ou armazenamento indisponível";}
    private void applyGrant(JSONObject g,long sent,long received)throws Exception{if(received-sent>5000)throw new IllegalStateException("Latência excessiva");long candidate=g.getLong("server")+(received-sent)/2;long local=SystemClock.elapsedRealtime();candidate+=Math.max(0,local-received);anchor=ready?Math.max(now(),candidate):candidate;anchorElapsed=local;guard=Math.max(2000,received-sent+500);lease=g.getLong("lease");expires=g.getLong("expires");uploadUntil=g.getLong("uploadUntil");windows=g.getJSONArray("windows");interval=g.getInt("interval");journeyAccuracy=Math.max(50,Math.min(500,g.optInt("journeyAccuracy",50)));markAccuracy=Math.max(5,Math.min(50,g.optInt("markAccuracy",50)));if(interval!=15&&interval!=30&&interval!=60&&interval!=120)throw new IllegalStateException();}
    private void persist() throws Exception {if(store!=null)store.save(new JSONObject().put("token",token).put("events",queue).put("uploadUntil",uploadUntil));}
    private static JSONArray batch(JSONArray q)throws Exception{JSONArray out=new JSONArray();for(int i=0;i<Math.min(200,q.length());i++)out.put(q.getJSONObject(i));return out;}
    private static JSONArray remaining(JSONArray q,JSONArray ack)throws Exception{HashSet<String> ids=new HashSet<>();for(int i=0;i<ack.length();i++)ids.add(ack.getString(i));JSONArray out=new JSONArray();for(int i=0;i<q.length();i++)if(!ids.contains(q.getJSONObject(i).getString("id")))out.put(q.getJSONObject(i));return out;}
    /** Never reuse or renew a refused bearer. Preserve the old queue before requesting a fresh grant. */
    static void flushOrRetain(Context ctx,int person,JourneyStore local,JSONObject previous)throws Exception{
        try{flushPrevious(local,previous);}
        catch(JourneyTransport.HttpError e){
            if(!e.oldGpsDenied())throw e;
            JSONObject pending=local.read();
            if(pending==null)throw new java.io.IOException("Fila anterior indisponível");
            JourneyStore.retainPrevious(ctx,person,local,pending,e.reason);
        }
    }
    /** Pending transmission only, no GPS access. Called after a fresh login to the same technician. */
    static void flushPrevious(JourneyStore local,JSONObject previous)throws Exception{
        JSONArray q=previous.getJSONArray("events");String tok=previous.getString("token");
        // Keep unacknowledged data on transient failure; never silently start a new shift over it.
        while(q.length()>0){JSONObject reply=JourneyTransport.sync(tok,batch(q));JSONArray next=remaining(q,reply.getJSONArray("ack"));if(next.length()==q.length())throw new java.io.IOException("Sem confirmação de lote");q=next;previous.put("events",q);local.save(previous);if(reply.optInt("dropped")>0)status="Alguns eventos recusados pelo servidor; consulte a gestão";}
        local.clear();
    }
    private void add(String kind,JSONObject gps,long t){if(!ready||destroyed)return;try{if(queue.length()>=4000)throw new IllegalStateException();t=Math.max(lastEvent,t);JSONObject o=new JSONObject().put("id",UUID.randomUUID().toString()).put("at",t).put("kind",kind);if(gps!=null)o.put("gps",gps);queue.put(o);lastEvent=t;persist();}catch(Exception e){removeGPS();shutdown("Fila local indisponível; coleta encerrada");}}
    private void personalPause(){if(!ready||ending||paused)return;paused=true;removeGPS();add("pause",null,Math.min(now(),expires));announce("Pausa pessoal · GPS desligado");sync();}
    private void personalResume(){if(!ready||ending||!paused)return;if(!permissions()||!inWindow(now())||now()+guard>=lease){announce("Pausa mantida · aguarde horário e conexão autorizados");sync();return;}paused=false;add("resume",null,now());nextCapture=0;announce("Retomada autorizada");sync();}
    private void pulse(){if(!running||destroyed)return;if(!ready)return;
        if(ending){removeGPS();if(!inflight)sync();return;}
        if(!permissions()){finish("Permissões removidas · coleta encerrada");return;}
        if(now()+guard>=expires){finish("Fim do expediente · GPS desligado");return;}
        if(!canCollect()){removeGPS();announce(paused?"Pausa pessoal · GPS desligado":!inWindow(now())?"Intervalo programado · GPS desligado":"Aguardando renovação do servidor · GPS desligado");}
        else{try{
            long elapsed=SystemClock.elapsedRealtime();
            if(!listening){
                // Aquisicao frequente, envio apenas na cadencia autorizada.
                long cadence=Math.min(30000L,Math.max(5000L,interval*500L));providerInfo="";acquisitionStarted=elapsed;
                for(String provider:new String[]{"fused",LocationManager.GPS_PROVIDER,LocationManager.NETWORK_PROVIDER}){
                    try{if(location.getAllProviders().contains(provider)&&location.isProviderEnabled(provider)){location.requestLocationUpdates(provider,cadence,0,this,Looper.getMainLooper());listening=true;providerInfo+=(providerInfo.isEmpty()?"":"/")+provider;}}catch(IllegalArgumentException|SecurityException ignored){}
                }
                if(listening)announce("Buscando localização · "+providerInfo);
            }
            if(nextCapture==0)nextCapture=elapsed+captureCadence();
            if(elapsed>=nextCapture){
                nextCapture=elapsed+captureCadence();
                Location p=candidate; candidate=null;
                long age=p==null?Long.MAX_VALUE:elapsed-p.getElapsedRealtimeNanos()/1000000L;
                long t=p==null?now():now()-age;
                if(p!=null&&age>=0&&age<=freshAge()&&lastEvent>0&&t-lastEvent<Math.max(1,interval-3)*1000L){candidate=p;nextCapture=elapsed+1000;if(elapsed-lastSync>=syncCadence())sync();return;}
                if(p!=null&&p.getAccuracy()<=journeyAccuracy&&age>=0&&age<=freshAge()&&inWindow(t)&&t+guard<lease&&t+guard<expires&&t>=lastEvent){
                    add("sample",new JSONObject().put("lat",p.getLatitude()).put("lng",p.getLongitude()).put("accuracy",p.getAccuracy()).put("mock",false).put("provider",p.getProvider()),t);
                    if(!running||destroyed)return;
                    observedAccuracy=p.getAccuracy();healthState=p.getAccuracy()<=50?"gps_ok":"gps_approx";announce((p.getAccuracy()<=50?"GPS confiável":"Posição aproximada")+" · "+Math.round(p.getAccuracy())+" m · "+p.getProvider()+" · fila "+queue.length()+" · "+providerSummary());
                }else{
                    add("unknown",null,now());
                    if(!running||destroyed)return;
                    healthState=listening?"gps_unknown":"gps_off";announce(listening?"Aguardando localização ≤ "+journeyAccuracy+" m · "+providerSummary()+" · última precisão "+(observedAccuracy==null?"—":Math.round(observedAccuracy)+" m"):"GPS indisponível · sem comprovação");
                }
            }
        }catch(Exception e){finish("GPS indisponível · coleta encerrada");return;}}
        if(SystemClock.elapsedRealtime()-lastSync>=syncCadence())sync();
    }
    @Override public void onLocationChanged(Location p){
        if(!canCollect()||p==null)return;
        long e=SystemClock.elapsedRealtime(),age=e-p.getElapsedRealtimeNanos()/1000000L;
        if(age<0||age>freshAge()||p.getElapsedRealtimeNanos()/1000000L<acquisitionStarted)return;
        long t=now()-age;
        if(!inWindow(t)||t+guard>=lease||t+guard>=expires||t<lastEvent)return;
        boolean mock=Build.VERSION.SDK_INT>=31?p.isMock():p.isFromMockProvider();
        if(!mock&&p.hasAccuracy()&&Float.isFinite(p.getAccuracy())&&p.getAccuracy()>=0)observedAccuracy=p.getAccuracy();
        if(mock){providerObservations.put(p.getProvider(),"simulado");candidate=null;lastGood=null;healthState="gps_unknown";announce("Localização simulada detectada · leitura recusada");return;}
        providerObservations.put(p.getProvider(),p.hasAccuracy()&&Float.isFinite(p.getAccuracy())&&p.getAccuracy()>0?Math.round(p.getAccuracy())+" m":"sem precisão");
        if(!p.hasAccuracy()||!Float.isFinite(p.getAccuracy())||p.getAccuracy()<=0||p.getAccuracy()>journeyAccuracy)return;
        if(!Double.isFinite(p.getLatitude())||!Double.isFinite(p.getLongitude())||Math.abs(p.getLatitude())>90||Math.abs(p.getLongitude())>180||(p.getLatitude()==0&&p.getLongitude()==0))return;
        moving=p.getAccuracy()>50||!p.hasSpeed()||!Float.isFinite(p.getSpeed())||p.getSpeed()>1.0f;
        if(moving&&nextCapture>e+captureCadence())nextCapture=e+captureCadence();
        if(candidate==null||e-candidate.getElapsedRealtimeNanos()/1000000L>freshAge()||p.getAccuracy()+age/1000.0<candidate.getAccuracy()+(e-candidate.getElapsedRealtimeNanos()/1000000L)/1000.0)candidate=new Location(p);
        if(p.getAccuracy()<=markAccuracy&&(lastGood==null||p.getElapsedRealtimeNanos()>=lastGood.getElapsedRealtimeNanos()))lastGood=new Location(p);
    }
    @Override public void onProviderDisabled(String provider){removeGPS();}@Override public void onProviderEnabled(String provider){}@Override public void onStatusChanged(String provider,int s,Bundle extras){}
    private String providerSummary(){StringBuilder b=new StringBuilder();for(String source:new String[]{"fused","gps","network"}){if(providerObservations.containsKey(source)){if(b.length()>0)b.append(" / ");b.append(source).append(": ").append(providerObservations.get(source));}}return b.length()>0?b.toString():providerInfo;}
    private void removeGPS(){moving=true;providerObservations.clear();providerInfo="";candidate=null;lastGood=null;observedAccuracy=null;healthState="waiting";nextCapture=0;if(listening){try{location.removeUpdates(this);}catch(SecurityException ignored){}listening=false;}}
    private void sync(){if(!ready||inflight||destroyed||(!ending&&SystemClock.elapsedRealtime()<retryAt))return;lastSync=SystemClock.elapsedRealtime();inflight=true;final JSONArray send;try{send=batch(queue);}catch(Exception e){shutdown("Fila inválida");return;}final JSONObject telemetry=health();final int person=tech;final long sent=SystemClock.elapsedRealtime();net.execute(()->{try{JSONObject reply=JourneyTransport.sync(token,send,telemetry);long recv=SystemClock.elapsedRealtime();h.post(()->{if(destroyed)return;inflight=false;retryFailures=0;retryAt=0;try{queue=remaining(queue,reply.getJSONArray("ack"));persist();if(!ending&&!reply.optBoolean("ended")&&queue.length()==0&&OfflineMarks.count(this,person)>0&&SystemClock.elapsedRealtime()>=markRetryAt){markRetryAt=SystemClock.elapsedRealtime()+30000;net.execute(()->{try{OfflineMarks.flush(this,person);h.post(()->{markRetryFailures=0;markRetryAt=0;});}catch(Exception ignored){h.post(()->markRetryAt=SystemClock.elapsedRealtime()+MobilePolicy.retryMillis(++markRetryFailures));}});}if(reply.optBoolean("ended")){ending=true;removeGPS();}else applyGrant(reply,sent,recv);if(ending&&queue.length()==0){store.clear();shutdown("Jornada encerrada · dados sincronizados");}else if(ending)sync();else if(reply.optInt("dropped")>0)announce("Eventos recusados · confira com a gestão");}catch(Exception x){shutdown("Sincronização interrompida; confira fila local");}});}catch(Exception e){h.post(()->{if(destroyed)return;inflight=false;failures++;retryAt=SystemClock.elapsedRealtime()+MobilePolicy.retryMillis(++retryFailures);if(e instanceof JourneyTransport.HttpError&&(((JourneyTransport.HttpError)e).code==401||((JourneyTransport.HttpError)e).code==403)){removeGPS();shutdown("Autorização revogada · fila protegida para conferência");}else if(ending)shutdown("Jornada encerrada · sincronize pendências ao reconectar");else announce("Sem comunicação · fila local "+queue.length()+" · nova tentativa automática");});}});}
    private void finish(String reason){if(ending)return;ending=true;removeGPS();if(!ready){shutdown(reason);return;}add("stop",null,Math.min(now(),expires));announce(reason);sync();}
    private void shutdown(String text){removeGPS();status=text;running=false;h.removeCallbacks(tick);stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();}
    @Override public void onTaskRemoved(Intent root){finish("Aplicativo removido · coleta encerrada");super.onTaskRemoved(root);}
    @Override public void onDestroy(){destroyed=true;running=false;if(current==this)current=null;h.removeCallbacksAndMessages(null);removeGPS();net.shutdownNow();super.onDestroy();}
    @Override public IBinder onBind(Intent i){return null;}
}
