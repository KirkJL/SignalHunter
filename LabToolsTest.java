import com.signalhunt.locator.LabTools;
public class LabToolsTest {
 public static void main(String[] args){
  if(!LabTools.digest("SHA-256","abc").equals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"))throw new AssertionError("SHA-256");
  if(LabTools.digest("SHA-512","abc").length()!=128)throw new AssertionError("SHA-512");
  if(!LabTools.assess("password123456").contains("Weak pattern"))throw new AssertionError("predictable sample");
  if(!LabTools.assess("").contains("Enter"))throw new AssertionError("empty");
  System.out.println("LabTools tests passed");
 }
}
