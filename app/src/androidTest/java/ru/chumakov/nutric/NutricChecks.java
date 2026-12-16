package ru.chumakov.nutric;

import android.app.Instrumentation;
import android.os.Bundle;
import java.time.LocalDate;
import java.util.Collections;
import java.io.IOException;

/** No external test libraries. All stores are in memory, separate from the user's database. */
public final class NutricChecks extends Instrumentation {
    private Bundle args;
    @Override public void onCreate(Bundle args) {
        this.args=args;
        start();
    }

    @Override public void onStart() {
        Bundle result=new Bundle();
        try (Store a=new Store(getTargetContext(),null); Store b=new Store(getTargetContext(),null)) {
            long id=a.register("test","oldpassword".toCharArray());
            check(id>0,"register");
            String code=a.newRecoveryCode(id);
            check(!a.resetPassword("test","incorrect","another".toCharArray()),"reject wrong code");
            check(a.resetPassword("test",code,"newpassword".toCharArray()),"reset");
            check(!a.resetPassword("test",code,"reused".toCharArray()),"reject reused code");
            check(a.login("test","oldpassword".toCharArray())<0,"old password rejected");
            check(a.login("test","newpassword".toCharArray())==id,"new password");
            a.cacheLabels(id,"hash",Collections.singletonList("Яблоко"));
            check(a.cachedLabels(0,"hash")==null,"cache isolated");
            check(a.cachedLabels(id,"hash").get(0).equals("Яблоко"),"cache hit");
            for (int i=0;i<55;i++) a.cacheLabels(id,"x"+i,Collections.singletonList("Рис"));
            check(a.cacheCount(id)==50 && a.cachedLabels(id,"hash")==null,"eviction");
            a.clearCache(id);
            check(a.cacheCount(id)==0,"clear");
            LocalDate day=LocalDate.now();
            Nutrition food=new Nutrition(150,10,5,20);
            long meal=a.saveMeal(id,0,"Рис",day.toString(),200,food,new byte[]{1,2});
            check(DiaryController.week(a.meals(id),day).get(6).total().calories==300,"daily total");
            check(DiaryController.week(a.meals(0),day).get(6).meals().isEmpty(),"exclude soap");
            DiaryController c=new DiaryController(a,id);
            c.draft=new DiaryController.Draft("Рис",day.toString(),"230",food,null);
            check(new DiaryController(a,id).draft==null,"draft session");
            String key=args.getString("key");
            if (key!=null) {
                String url="http://10.0.2.2:18203";
                try {
                    DiarySync.exchange(a.getWritableDatabase(),id,"http://127.0.0.1:1",key);
                    throw new AssertionError("offline");
                } catch (IOException expected) {}
                check(DiarySync.pending(a.getReadableDatabase(),id)==1,"queue retained");
                check(DiarySync.exchange(a.getWritableDatabase(),id,url,key)==0,"sent");
                DiarySync.exchange(b.getWritableDatabase(),2,url,key);
                check(b.meals(2).size()==1,"received");
                long copy=b.meals(2).get(0).id();
                check(b.meal(2,copy).photo()==null,"photo stays local");
                b.saveMeal(2,copy,"Рис",day.toString(),125,food,null);
                DiarySync.exchange(b.getWritableDatabase(),2,url,key);
                DiarySync.exchange(a.getWritableDatabase(),id,url,key);
                check(a.meal(id,meal).grams()==125 && a.meal(id,meal).photo()!=null,"remote edit");
                a.deleteMeal(id,meal);
                DiarySync.exchange(a.getWritableDatabase(),id,url,key);
                DiarySync.exchange(b.getWritableDatabase(),2,url,key);
                check(b.meals(2).isEmpty(),"remote deletion");
            }
            result.putString("stream","PASS recovery, cache, weekly totals, draft"+(key!=null?", queue + bidirectional sync":""));
            finish(-1,result);
        } catch(Throwable t) {
            result.putString("stream",android.util.Log.getStackTraceString(t));
            finish(0,result);
        }
    }

    private static void check(boolean ok,String message) {
        if (!ok) throw new AssertionError(message);
    }
}
