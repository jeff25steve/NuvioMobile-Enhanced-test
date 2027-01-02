import java.lang.reflect.Proxy;
import java.util.Optional;
import org.gradle.tooling.events.*;
import org.gradle.tooling.events.task.*;
public final class PublicHostToolingLauncherTest {
    private static final String COMPILE=":composeApp:compileAndroidMain",HOST=":composeApp:testAndroidHostTest",KEY="a".repeat(32);
    @SuppressWarnings("unchecked") static <T> T mock(Class<T> type,java.util.Map<String,Object> fields){
        return (T)Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},(o,m,args)->fields.get(m.getName()));
    }
    static TaskOperationDescriptor task(String name){return mock(TaskOperationDescriptor.class,java.util.Map.of("getTaskPath",name));}
    static FinishEvent store(String owner,boolean success){
        var descriptor=mock(OperationDescriptor.class,java.util.Map.of("getParent",task(owner),"getDisplayName","Store entry "+KEY+" in local build cache"));
        OperationResult result=success?mock(SuccessResult.class,java.util.Map.of()):mock(OperationResult.class,java.util.Map.of());
        return mock(FinishEvent.class,java.util.Map.of("getDescriptor",descriptor,"getResult",result));
    }
    static FinishEvent terminal(String owner,boolean fresh){
        var result=mock(TaskSuccessResult.class,java.util.Map.of("isUpToDate",!fresh,"isFromCache",false));
        return mock(FinishEvent.class,java.util.Map.of("getDescriptor",task(owner),"getResult",result));
    }
    static PublicHostToolingLauncher.Witness one(boolean compile,boolean success,String owner){
        var w=new PublicHostToolingLauncher.Witness();w.statusChanged(store(owner,success));w.statusChanged(terminal(COMPILE,compile));return w;
    }
    static void need(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args){
        need(one(true,true,COMPILE).key().equals(Optional.of(KEY)));
        need(one(true,true,":other:compile").key().isEmpty());
        need(one(false,true,COMPILE).key().isEmpty());
        need(one(true,false,COMPILE).key().isEmpty());
        var duplicate=one(true,true,COMPILE);duplicate.statusChanged(store(COMPILE,true));need(duplicate.key().isEmpty());
        var host=one(true,true,COMPILE);host.statusChanged(terminal(HOST,true));need(host.key().isEmpty());
        var app=one(true,true,COMPILE);app.statusChanged(terminal(":androidApp:assemble",true));need(app.key().isEmpty());
        var testCompile=one(true,true,COMPILE);testCompile.statusChanged(terminal(":composeApp:compileAndroidHostTest",true));need(testCompile.key().isEmpty());
        var unrelated=one(true,true,COMPILE);unrelated.statusChanged(store(":other:compile",true));need(unrelated.key().equals(Optional.of(KEY)));
        var missingCompile=new PublicHostToolingLauncher.Witness();missingCompile.statusChanged(store(COMPILE,true));need(missingCompile.key().isEmpty());
        var extraTest=one(true,true,COMPILE);extraTest.statusChanged(terminal(":composeApp:testOther",true));need(extraTest.key().isEmpty());
        var buildTest=one(true,true,COMPILE);buildTest.statusChanged(terminal(":buildSrc:test",true));need(buildTest.key().isEmpty());
        System.out.println("Public Tooling compiler-only event guard: 12/12 passed");
    }
}
