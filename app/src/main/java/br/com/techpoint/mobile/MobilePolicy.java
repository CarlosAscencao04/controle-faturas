package br.com.techpoint.mobile;
/** No faster than the server grant; never changes the authorized work windows. */
final class MobilePolicy {
 static int captureSeconds(int authorized, boolean moving, int battery){
   int base=Math.max(15,authorized);
   if(!moving||(battery>=0&&battery<20))return Math.max(base,Math.min(60,base*2));
   return base;
 }
 static long retryMillis(int failures){return Math.min(60000L,2000L*(1L<<Math.min(5,Math.max(0,failures-1))));}
}
