package dev.junseo.oneinstall.fixture;
import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;
public class FixtureActivity extends Activity {
 @Override public void onCreate(Bundle b) { super.onCreate(b); TextView t=new TextView(this); t.setText("OneInstall 설치 테스트 성공"); t.setTextSize(24); t.setPadding(48,80,48,48); setContentView(t); }
}
