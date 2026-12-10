package br.com.techpoint.mobile;
public class MobilePolicyTest {
 public static void main(String[] args){
  for(int i:new int[]{15,30,60,120})for(boolean moving:new boolean[]{true,false})for(int battery:new int[]{-1,0,19,20,100}){int out=MobilePolicy.captureSeconds(i,moving,battery);if(out<i||out>Math.max(i,60)||out>2*i)throw new AssertionError("cadência");}
  if(MobilePolicy.captureSeconds(15,true,90)!=15||MobilePolicy.captureSeconds(15,false,90)!=30||MobilePolicy.captureSeconds(30,true,19)!=60)throw new AssertionError("adaptativo");
  long prev=0;for(int i=1;i<=100;i++){long n=MobilePolicy.retryMillis(i);if(n<prev||n>60000)throw new AssertionError("retry");prev=n;}
  System.out.println("MobilePolicy: 40 combinações, 3 casos e 100 tentativas aprovados");
 }
}
