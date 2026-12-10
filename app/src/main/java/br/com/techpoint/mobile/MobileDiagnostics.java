package br.com.techpoint.mobile;
import android.os.SystemClock;
import javax.net.ssl.SSLException;
import java.net.*;
/** In-memory only, no URLs, tokens, coordinates, identities or raw exception messages. */
final class MobileDiagnostics {
 private static String state="Ainda sem teste";private static long ms=-1,at;private static int ok,errors,tls;
 static synchronized void http(int code,long elapsed){ms=elapsed;at=SystemClock.elapsedRealtime();state="HTTP "+code;if(code>=200&&code<300)ok++;else errors++;}
 static synchronized void failure(Throwable e){at=SystemClock.elapsedRealtime();ms=-1;errors++;if(e instanceof SSLException){tls++;state="TLS: certificado ou negociação recusada";}else if(e instanceof SocketTimeoutException)state="Tempo limite de conexão";else if(e instanceof UnknownHostException)state="DNS indisponível";else if(e instanceof ConnectException)state="Servidor inacessível";else state="Falha de transporte ou resposta";}
 static synchronized void ssl(){tls++;errors++;ms=-1;at=SystemClock.elapsedRealtime();state="TLS: certificado recusado pelo WebView";}
 static synchronized String summary(){return state+(ms>=0?" · "+ms+" ms até cabeçalhos":"")+(at>0?" · há "+(SystemClock.elapsedRealtime()-at)/1000+" s":"");}
 static synchronized String report(){return summary()+"\nHTTP 2xx: "+ok+" · Falhas: "+errors+" · TLS: "+tls;}
}
