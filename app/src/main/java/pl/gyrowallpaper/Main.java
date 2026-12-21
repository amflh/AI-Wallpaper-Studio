package pl.gyrowallpaper;
import android.app.*;import android.os.*;import android.content.*;import android.graphics.*;import android.net.Uri;import android.view.*;import android.widget.*;import java.io.*;
public class Main extends Activity {
 ImageView preview; SharedPreferences prefs;
 public void onCreate(Bundle b){super.onCreate(b);prefs=getSharedPreferences("wall",0);LinearLayout l=new LinearLayout(this);l.setOrientation(1);l.setPadding(24,24,24,24);setContentView(l);
 TextView title=new TextView(this);title.setText("Gyro Wallpaper");title.setTextSize(30);l.addView(title);
 preview=new ImageView(this);preview.setScaleType(ImageView.ScaleType.CENTER_CROP);l.addView(preview,new LinearLayout.LayoutParams(-1,0,1));load();
 button(l,"Wybierz zdjęcie",()->{Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("image/*");i.addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(i,1);});
 TextView t=new TextView(this);t.setText("Siła ruchu");l.addView(t);SeekBar s=new SeekBar(this);s.setMax(100);s.setProgress(prefs.getInt("strength",45));l.addView(s);s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar b,int v,boolean u){prefs.edit().putInt("strength",v).apply();}public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}});
 button(l,"Ustaw tapetę",()->{try{Intent i=new Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER);i.putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,new ComponentName(this,Wall.class));startActivity(i);}catch(Exception e){Toast.makeText(this,"Nie można otworzyć podglądu",0).show();}});
 }
 void button(LinearLayout l,String text,Runnable r){Button b=new Button(this);b.setText(text);l.addView(b);b.setOnClickListener(v->r.run());}
 protected void onActivityResult(int req,int res,Intent data){super.onActivityResult(req,res,data);if(req==1&&res==RESULT_OK&&data!=null&&data.getData()!=null){try{Bitmap bmp=Wall.decode(getContentResolver(),data.getData());if(bmp==null)throw new IOException();File tmp=new File(getFilesDir(),"new.jpg");try(FileOutputStream out=new FileOutputStream(tmp)){bmp.compress(Bitmap.CompressFormat.JPEG,94,out);}if(!tmp.renameTo(new File(getFilesDir(),"wall.jpg")))throw new IOException();load();}catch(Exception e){Toast.makeText(this,"Nie udało się odczytać zdjęcia",0).show();}}}
 void load(){Bitmap b=BitmapFactory.decodeFile(new File(getFilesDir(),"wall.jpg").getPath());preview.setImageBitmap(b);preview.setContentDescription(b==null?"Wybierz zdjęcie":"Podgląd zdjęcia");}
}