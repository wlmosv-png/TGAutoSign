package io.github.wlmosv_png.tgautosign;
import java.security.MessageDigest;
public final class ProjectArtworkTest {
 public static void main(String[] args)throws Exception {
 int n=0;
 { byte[] raw=ProjectArtwork.png("TIMChatExport");
 StringBuilder hash=new StringBuilder();for(byte b:MessageDigest.getInstance("SHA-256").digest(raw))hash.append(String.format("%02x",b));
 if(!hash.toString().equals("498c064ad9a469b02527d87e3bb562ecf2a51ab33a5b75610a480ea2dba34090"))throw new AssertionError("Original bytes changed: TIMChatExport");
 if(raw.length!=23471||raw[0]!=(byte)0x89||raw[1]!='P'||raw[2]!='N'||raw[3]!='G')throw new AssertionError("Invalid PNG");n+=2; }
 { byte[] raw=ProjectArtwork.png("WPAForge");
 StringBuilder hash=new StringBuilder();for(byte b:MessageDigest.getInstance("SHA-256").digest(raw))hash.append(String.format("%02x",b));
 if(!hash.toString().equals("2050d06e3ed4b8c19b429d92be95c6ff51d28b81b6b06048b37974a7bac6a199"))throw new AssertionError("Original bytes changed: WPAForge");
 if(raw.length!=5373||raw[0]!=(byte)0x89||raw[1]!='P'||raw[2]!='N'||raw[3]!='G')throw new AssertionError("Invalid PNG");n+=2; }
 { byte[] raw=ProjectArtwork.png("ScreenBox");
 StringBuilder hash=new StringBuilder();for(byte b:MessageDigest.getInstance("SHA-256").digest(raw))hash.append(String.format("%02x",b));
 if(!hash.toString().equals("b36649ea008a42f1e15dac1a30856b76ab7e964b6584b9759d22b288ab373d8d"))throw new AssertionError("Original bytes changed: ScreenBox");
 if(raw.length!=19525||raw[0]!=(byte)0x89||raw[1]!='P'||raw[2]!='N'||raw[3]!='G')throw new AssertionError("Invalid PNG");n+=2; }
 try {ProjectArtwork.png("unknown");throw new AssertionError("Unknown project accepted");}catch(IllegalArgumentException expected){n++;}
 System.out.println("ProjectArtworkTest PASS "+n);
 }
}
