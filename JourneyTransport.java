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
    static final class HttpError extends IOException { final int code; HttpError(int code){super("Servidor retornou HTTP "+code);this.code=code;} }
    static JSONObject request(String path, JSONObject data, String cookie, String csrf, String bearer) throws Exception {
        if(!path.startsWith("/jornada/api/"))throw new IOException("Rota inválida");
        HttpsURLConnection c=(HttpsURLConnection)new URL(ORIGIN+path).openConnection();
        c.setInstanceFollowRedirects(false);c.setConnectTimeout(5000);c.setReadTimeout(5000);c.setUseCaches(false);
        c.setRequestProperty("Accept","application/json");
        if(cookie!=null&&!cookie.isEmpty())c.setRequestProperty("Cookie",cookie);
        if(csrf!=null){c.setRequestProperty("X-CSRFToken",csrf);c.setRequestProperty("Origin",ORIGIN);c.setRequestProperty("Referer",ORIGIN+"/mobile/");}
        if(bearer!=null)c.setRequestProperty("Authorization","Bearer "+bearer);
        try {
            if(data!=null){byte[] b=data.toString().getBytes(StandardCharsets.UTF_8);c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");c.setFixedLengthStreamingMode(b.length);try(OutputStream out=c.getOutputStream()){out.write(b);}}
            int code=c.getResponseCode();
            if(code<200||code>=300)throw new HttpError(code);
            if(cookie!=null){for(java.util.Map.Entry<String,java.util.List<String>> h:c.getHeaderFields().entrySet())if(h.getKey()!=null&&h.getKey().equalsIgnoreCase("Set-Cookie"))for(String v:h.getValue())CookieManager.getInstance().setCookie(ORIGIN,v);}
            try(InputStream in=c.getInputStream();ByteArrayOutputStream buf=new ByteArrayOutputStream()){byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1){buf.write(b,0,n);if(buf.size()>512000)throw new IOException("Resposta muito grande");}return new JSONObject(buf.toString("UTF-8"));}
        } finally {c.disconnect();}
    }
    static JSONObject bootstrap(String cookie) throws Exception {return request("/jornada/api/bootstrap/",null,cookie,null,null);}
    static JSONObject start(String cookie,JSONObject boot) throws Exception {
        String current=CookieManager.getInstance().getCookie(ORIGIN+"/mobile/");
        return request("/jornada/api/start/",new JSONObject().put("consent","jornada24-v1"),cookie,boot.getString("csrf"),null);
    }
    static JSONObject sync(String token,JSONArray events) throws Exception {return sync(token,events,null);}
    static JSONObject sync(String token,JSONArray events,JSONObject health) throws Exception {JSONObject d=new JSONObject().put("events",events);if(health!=null)d.put("health",health);return request("/jornada/api/sync/",d,null,null,token);}
}
