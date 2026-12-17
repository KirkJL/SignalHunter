package com.signalhunt.locator;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
public final class LabTools {
    private LabTools(){}
    public static String digest(String algorithm,String sample){
        try{byte[] bytes=MessageDigest.getInstance(algorithm).digest(sample.getBytes(StandardCharsets.UTF_8));StringBuilder hex=new StringBuilder();for(byte b:bytes)hex.append(String.format(Locale.US,"%02x",b&255));return hex.toString();}catch(java.security.NoSuchAlgorithmException e){throw new IllegalArgumentException("Unsupported digest",e);}
    }
    public static String assess(String text){
        if(text.isEmpty())return "Enter a made-up sample password.";
        int length=text.codePointCount(0,text.length());
        boolean predictable=text.toLowerCase(Locale.ROOT).matches(".*(password|qwerty|123456|letmein|admin).*")||text.matches("(.)\\1+");
        String category=length<8||predictable?"Weak pattern":length<15?"Shorter than recommended":"Longer sample";
        return category+"\nLength: "+length+" characters\n"+(predictable?"Recognizable pattern detected.\n":"")+"Length alone does not establish strength. Use unique randomly generated passwords or multiword passphrases and MFA for real accounts.";
    }
}
