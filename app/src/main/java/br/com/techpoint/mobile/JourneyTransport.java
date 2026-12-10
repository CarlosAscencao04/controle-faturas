package br.com.techpoint.mobile;

import android.webkit.CookieManager;
import java.io.*;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;
import java.nio.charset.StandardCharsets;
import org.json.*;

/** Only the configured HTTPS origin; platform certificate validation remains enabled. */
final class JourneyTransport {
    static final String ORIGIN="https://192.168.114.207:8001";
    static final class HttpError extends IOException { final int code; final String reason; HttpError(int code,String phase,String reason){super("HTTP "+code+" · "+phase+(reason.isEmpty()?"":" · "+reason));this.code=code;this.reason=reason;}
        boolean oldGpsDenied(){return code==403 && (reason.equals("Autorização encerrada") || reason.equals("Jornada alterada"));}
        boolean oldMarkDenied(){return code==403 && reason.equals("Autorização indisponível; preserve a fila para conferência");} }
    static JSONObject request(String path, JSONObject data, String cookie, String csrf, String bearer) throws Exception {
        if(!path.startsWith("/jornada/api/"))throw new IOException("Rota inválida");
        long started=android.os.SystemClock.elapsedRealtime();
        HttpsURLConnection c=(HttpsURLConnection)new URL(ORIGIN+path).openConnection();
        c.setInstanceFollowRedirects(false);c.setConnectTimeout(5000);c.setReadTimeout(5000);c.setUseCaches(false);
        c.setRequestProperty("Accept","application/json");
        if(cookie!=null&&!cookie.isEmpty())c.setRequestProperty("Cookie",cookie);
        if(csrf!=null){c.setRequestProperty("X-CSRFToken",csrf);c.setRequestProperty("Origin",ORIGIN);c.setRequestProperty("Referer",ORIGIN+"/mobile/");}
        if(bearer!=null)c.setRequestProperty("Authorization","Bearer "+bearer);
        try {
            if(data!=null){byte[] b=data.toString().getBytes(StandardCharsets.UTF_8);c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");c.setFixedLengthStreamingMode(b.length);try(OutputStream out=c.getOutputStream()){out.write(b);}}
            int code=c.getResponseCode();
            MobileDiagnostics.http(code,android.os.SystemClock.elapsedRealtime()-started);
            if(code<200||code>=300)throw describe(c,code,path);
            if(cookie!=null){for(java.util.Map.Entry<String,java.util.List<String>> h:c.getHeaderFields().entrySet())if(h.getKey()!=null&&h.getKey().equalsIgnoreCase("Set-Cookie"))for(String v:h.getValue())CookieManager.getInstance().setCookie(ORIGIN,v);}
            try(InputStream in=c.getInputStream();ByteArrayOutputStream buf=new ByteArrayOutputStream()){byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1){buf.write(b,0,n);if(buf.size()>512000)throw new IOException("Resposta muito grande");}return new JSONObject(buf.toString("UTF-8"));}
        } catch(Exception e){if(!(e instanceof HttpError))MobileDiagnostics.failure(e);throw e;} finally {c.disconnect();}
    }
    private static String phase(String path){
        if(path.endsWith("/bootstrap/"))return "verificação da sessão";
        if(path.endsWith("/start/"))return "início da jornada";
        if(path.endsWith("/sync/"))return "sincronização GPS";
        if(path.endsWith("/offline-mark/"))return "sincronização de ponto offline";
        return "solicitação";
    }
    private static HttpError describe(HttpsURLConnection c,int code,String path){
        String reason="";
        // Only display known, non-sensitive messages; never output cookies, tokens, or raw HTML.
        try(InputStream in=c.getErrorStream()){
            if(in!=null){ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[1024];int n;while(out.size()<8192&&(n=in.read(b,0,Math.min(b.length,8192-out.size())))>0)out.write(b,0,n);String body=new String(out.toByteArray(),StandardCharsets.UTF_8);
                try{String msg=new JSONObject(body).optString("error");
                    switch(msg){
                    case "HTTPS obrigatório":case "Autorização encerrada":case "Jornada alterada":
                    case "Autorização indisponível; preserve a fila para conferência":
                    case "Sessão expirada. Entre novamente.":case "Autorização ausente":
                    case "Fora da jornada autorizada, intervalo ou afastamento.":
                    case "Acesso exclusivo do técnico vinculado e ativo.":
                    case "Captura fora da autorização; preserve a fila":reason=msg;break;
                    default:break;}
                }catch(JSONException ignored){if(code==403&&body.toLowerCase(java.util.Locale.ROOT).contains("csrf"))reason="validação CSRF recusada";}
            }
        }catch(Exception ignored){}
        return new HttpError(code,phase(path),reason);
    }
    private static String cookieValue(String cookies,String name){
        if(cookies==null)return null;
        for(String part:cookies.split(";")){String v=part.trim();if(v.startsWith(name+"="))return v.substring(name.length()+1);}
        return null;
    }
    static JSONObject bootstrap(String cookie) throws Exception {return request("/jornada/api/bootstrap/",null,cookie,null,null);}
    static JSONObject start(String cookie,JSONObject boot) throws Exception {
        String current=CookieManager.getInstance().getCookie(ORIGIN+"/mobile/");
        String session=cookieValue(cookie,"sessionid");
        if(session==null||session.isEmpty()||!session.equals(cookieValue(current,"sessionid")))throw new HttpError(401,"início da jornada","sessão alterada; confira o login");
        return request("/jornada/api/start/",new JSONObject().put("consent","jornada24-v1"),current,boot.getString("csrf"),null);
    }
    static JSONObject sync(String token,JSONArray events) throws Exception {return sync(token,events,null);}
    static JSONObject sync(String token,JSONArray events,JSONObject health) throws Exception {JSONObject d=new JSONObject().put("events",events);if(health!=null)d.put("health",health);return request("/jornada/api/sync/",d,null,null,token);}
}
