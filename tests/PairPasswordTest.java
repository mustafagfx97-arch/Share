package com.directlink;
public class PairPasswordTest {
 public static void main(String[] args)throws Exception{
  String a=PairPassword.derive("Home-Link-2026"),b=PairPassword.derive("Home-Link-2026"),c=PairPassword.derive("home-Link-2026");
  if(!a.matches("[0-9a-f]{32}")||!a.equals(b)||a.equals(c))throw new AssertionError("Password derivation mismatch");
  try{PairPassword.derive("1234");throw new AssertionError("Short password accepted");}catch(IllegalArgumentException expected){}
  System.out.println("PASS: deterministic password derivation, case sensitivity, minimum length");
 }
}
