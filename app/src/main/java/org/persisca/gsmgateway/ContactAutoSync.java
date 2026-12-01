package org.persisca.gsmgateway;

import android.content.Context;
import java.util.concurrent.*;

/** Optional additive Android-to-Gateway sync, scoped to the paired account; never writes Android contacts. */
final class ContactAutoSync implements AutoCloseable{
    private final ScheduledExecutorService worker=Executors.newSingleThreadScheduledExecutor();
    private volatile boolean closed;
    ContactAutoSync(Context context,GatewayConfig cfg,String spki)throws Exception{
        Context app=context.getApplicationContext();
        PhonebookVault scope=new PhonebookVault(app,cfg,spki);
        PrivatePhonebook book=PhonebookVault.book(app,cfg,spki);
        worker.scheduleWithFixedDelay(()->{
            if(closed)return;
            try{
                String tenant=scope.lastTenant();
                if(tenant==null||!scope.autoSync(tenant)||!AndroidContacts.allowed(app))return;
                java.util.List<ContactTransfer.Contact> data=AndroidContacts.read(app);
                if(closed||!scope.autoSync(tenant)||!tenant.equals(scope.lastTenant()))return;
                PrivatePhonebook.ImportResult r=book.importContacts(tenant,data,true);
                if(r.changed()){GatewayLog.add(app,"Phonebook automatic sync completed; added="+r.added+" merged="+r.merged+" updated="+r.updated);GatewayService.phonebookChanged();}
            }catch(Exception e){if(!closed)GatewayLog.add(app,"Phonebook automatic sync unavailable: "+e.getClass().getSimpleName());}
        },15,60,TimeUnit.SECONDS);
    }
    public void close(){closed=true;worker.shutdownNow();}
}
