package br.com.techpoint.mobile;
import android.content.Context;
import java.io.File;
import org.json.*;
/** Each evidence is atomic, encrypted and isolated by technician. Never uploaded under another account. */
final class OfflineMarks {
    private static String prefix(int tech){return "mark25_"+tech+"_";}
    private static File[] files(Context c,int tech){File[] f=c.getNoBackupFilesDir().listFiles((dir,n)->n.startsWith(prefix(tech))&&n.endsWith(".bin"));return f==null?new File[0]:f;}
    static synchronized int count(Context c,int tech){return files(c,tech).length;}
    static int heldCount(Context c,int tech){File[] f=c.getNoBackupFilesDir().listFiles((dir,n)->n.startsWith("mark25_retida_"+tech+"_")&&n.endsWith(".bin"));return f==null?0:f.length;}
    private static void retain(Context c,int tech,JourneyStore store,JSONObject item,String reason)throws Exception{
        String id=java.util.UUID.fromString(item.getJSONObject("mark").getString("id")).toString();
        JourneyStore held=new JourneyStore(c,tech,"mark25_retida_"+tech+"_"+id+".bin");
        JSONObject existing=held.read();
        if(existing!=null){if(!existing.getJSONObject("mark").toString().equals(item.getJSONObject("mark").toString())||!existing.getString("token").equals(item.getString("token")))throw new java.io.IOException("Conflito de arquivo protegido");}
        else{JSONObject copy=new JSONObject(item.toString()).put("retainedReason",reason).put("retainedAt",java.time.Instant.now().toString());held.save(copy);JSONObject checked=held.read();if(checked==null||!copy.toString().equals(checked.toString()))throw new java.io.IOException("Selfie protegida não conferida");}
        store.clear();if(store.read()!=null)throw new java.io.IOException("Marcação original não liberada");
    }
    static synchronized void add(Context c,int tech,String token,JSONObject mark)throws Exception{
        if(count(c,tech)>=10)throw new java.io.IOException("Fila de selfies cheia; sincronize antes de continuar");
        String name=prefix(tech)+java.util.UUID.fromString(mark.getString("id"))+".bin";
        new JourneyStore(c,tech,name).save(new JSONObject().put("token",token).put("mark",mark));
    }
    private static final java.util.HashSet<Integer> BUSY=new java.util.HashSet<>();
    static int flush(Context c,int tech)throws Exception{
        synchronized(BUSY){if(!BUSY.add(tech))return 0;}
        try {int n=0;
        for(File f:files(c,tech)){
            JourneyStore store=new JourneyStore(c,tech,f.getName());JSONObject item=store.read();if(item==null)continue;
            JSONObject mark=item.getJSONObject("mark");JSONObject reply;
            try{reply=JourneyTransport.request("/jornada/api/offline-mark/",mark,null,null,item.getString("token"));}
            catch(JourneyTransport.HttpError e){if(!e.oldMarkDenied())throw e;retain(c,tech,store,item,e.reason);continue;}
            if(!mark.getString("id").equals(reply.optString("ack")))throw new java.io.IOException("Sem confirmação de marcação");
            store.clear();n++;
        }return n;}finally{synchronized(BUSY){BUSY.remove(tech);}}
    }
}
