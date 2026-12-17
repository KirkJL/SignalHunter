import com.signalhunt.locator.SignalMath;
public class SignalMathTest {
  static void ok(boolean v) { if(!v) throw new AssertionError(); }
  public static void main(String[] args) {
    ok(SignalMath.distance(-59,-59,2.5)==1);
    ok(SignalMath.distance(-80,-59,2.5)>SignalMath.distance(-40,-59,2.5));
    ok(SignalMath.smooth(Double.NaN,-60)==-60);
    ok(SignalMath.smooth(-60,-40)==-53);
    ok(!SignalMath.valid(-32768)); ok(SignalMath.valid(-100));
    ok(SignalMath.fresh(1000,15000,true)); ok(!SignalMath.fresh(1000,16000,true));
    ok(SignalMath.fresh(1000,16000,false)); ok(!SignalMath.fresh(1000,46000,false));
    ok(SignalMath.proximity(-35).equals("VERY HOT"));
    System.out.println("SignalMath tests passed");
  }
}
