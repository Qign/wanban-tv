package tv.wanban.service.apps;
import java.util.concurrent.*;
import org.junit.After;
import org.junit.Test;
import tv.wanban.sdk.*;
import static org.junit.Assert.*;

public class AppJobsTest {
    private final LinkedBlockingQueue<Runnable> main=new LinkedBlockingQueue<>();
    private Throwable failure;
    private final AppSession session=new AppSession(main::add,error->failure=error);
    @After public void close(){session.close();}
    private Runnable next()throws Exception {
        Runnable delivery=main.poll(5,TimeUnit.SECONDS);assertNotNull("completion queued",delivery);return delivery;
    }
    @Test public void callableRunsOffMainAndResultRunsOnDeliveryThread()throws Exception {
        Thread owner=Thread.currentThread();boolean[] called={false};
        session.run(()->{assertNotSame(owner,Thread.currentThread());return 42;},(value,error)->{
            assertSame(owner,Thread.currentThread());assertEquals(Integer.valueOf(42),value);
            assertNull(error);called[0]=true;
        });
        next().run();assertTrue(called[0]);assertNull(failure);
    }
    @Test public void delayedAndRepeatedResultsUseMainAndMonotonicCounts()throws Exception {
        Thread owner=Thread.currentThread();long[] ticks={0};
        AppTask repeat=session.repeat(0,100,(count,error)->{
            assertSame(owner,Thread.currentThread());assertNull(error);assertEquals(++ticks[0],count.longValue());
        });
        next().run();next().run();repeat.cancel();assertEquals(2,ticks[0]);assertNull(failure);
        boolean[] once={false};session.after(0,(count,error)->{once[0]=true;assertEquals(Long.valueOf(1),count);});
        next().run();assertTrue(once[0]);
    }
    @Test public void stalledMainDoesNotAccumulateTimerCatchup()throws Exception {
        session.repeat(0,100,(count,error)->{});
        Runnable pending=next();
        assertNull(main.poll(180,TimeUnit.MILLISECONDS));
        pending.run();assertNotNull(next());
    }
    @Test public void cancelSuppressesAlreadyQueuedTimerDelivery()throws Exception {
        boolean[] called={false};AppTask timer=session.after(0,(value,error)->called[0]=true);
        Runnable queued=next();timer.cancel();queued.run();assertFalse(called[0]);
    }
    @Test public void closeSuppressesTimerAndWorkerResultsAndRetainedHandle()throws Exception {
        int[] calls={0};
        session.after(0,(value,error)->calls[0]++);Runnable timer=next();
        session.run(()->42,(value,error)->calls[0]++);Runnable worker=next();
        session.close();timer.run();worker.run();
        session.after(0,(v,e)->calls[0]++);session.run(()->42,(v,e)->calls[0]++);
        assertEquals(0,calls[0]);assertTrue(main.isEmpty());
    }
    @Test public void timerAndWorkerShareSessionQuotaAndCancelFreesCapacity()throws Exception {
        AppTask[] timers=new AppTask[16];
        for(int i=0;i<16;i++)timers[i]=session.after(30000,(value,error)->fail("unexpected timer"));
        String[] error={null};session.run(()->42,(value,problem)->error[0]=problem);
        next().run();assertEquals("TOO_MANY_TASKS",error[0]);
        timers[0].cancel();boolean[] success={false};
        session.run(()->42,(value,problem)->success[0]=problem==null&&value==42);
        next().run();assertTrue(success[0]);
    }
    @Test public void rejectedCallbacksCanStillBeCancelled()throws Exception {
        for(int i=0;i<16;i++)session.after(30000,(v,e)->{});
        boolean[] called={false};
        AppTask rejected=session.run(()->42,(v,e)->called[0]=true);
        Runnable result=next();rejected.cancel();result.run();assertFalse(called[0]);
        rejected=session.after(0,(v,e)->called[0]=true);
        result=next();rejected.cancel();result.run();assertFalse(called[0]);
    }
    @Test public void invalidTimersAndTaskFailuresUseErrorCallback()throws Exception {
        String[] error={null};
        session.repeat(0,99,(value,problem)->error[0]=problem);next().run();assertEquals("INVALID_INTERVAL",error[0]);
        session.after(-1,(value,problem)->error[0]=problem);next().run();assertEquals("INVALID_TIMER",error[0]);
        session.run(()->{throw new Exception("private implementation detail");},(value,problem)->error[0]=problem);
        next().run();assertEquals("IO_ERROR",error[0]);assertNull(failure);
    }
    @Test public void callbackFailureClosesSessionAndCancelsRecurringTimer()throws Exception {
        IllegalStateException thrown=new IllegalStateException("callback failed");
        session.repeat(0,100,(value,error)->{throw thrown;});next().run();
        assertSame(thrown,failure);assertTrue(session.closed);assertTrue(main.isEmpty());
    }
    @Test public void fatalWorkerErrorUsesHostFailureBoundary()throws Exception {
        LinkageError fatal=new LinkageError("broken app");
        session.run(()->{throw fatal;},(value,error)->fail("fatal must not be a normal result"));
        next().run();assertSame(fatal,failure);assertTrue(session.closed);
    }
    @Test public void cancellingWorkInterruptsCooperativeTask()throws Exception {
        CountDownLatch started=new CountDownLatch(1),interrupted=new CountDownLatch(1);
        AppTask task=session.run(()->{
            started.countDown();try{new CountDownLatch(1).await();}
            catch(InterruptedException expected){interrupted.countDown();throw expected;}return true;
        },(value,error)->fail("cancelled result"));
        assertTrue(started.await(5,TimeUnit.SECONDS));task.cancel();
        assertTrue(interrupted.await(5,TimeUnit.SECONDS));
    }
}
