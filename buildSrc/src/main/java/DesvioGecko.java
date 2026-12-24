import com.android.build.api.instrumentation.AsmClassVisitorFactory;
import com.android.build.api.instrumentation.ClassContext;
import com.android.build.api.instrumentation.ClassData;
import com.android.build.api.instrumentation.InstrumentationParameters;
import java.util.Set;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * O GeckoView só procura as bibliotecas e o omni.ja dentro do APK. Aqui, na compilação, as três perguntas que ele faz ao
 * Android ("onde está a biblioteca", "carregue a biblioteca" e "onde está o APK") passam a ir para br.com.hubweb.GeckoExterno,
 * que responde com a pasta do Gecko baixado ou, com ele embutido, repassa ao Android.
 * Se uma versão nova do GeckoView mudar esses pontos, a build para com erro em vez de gerar um app que não abre.
 */
public abstract class DesvioGecko implements AsmClassVisitorFactory<InstrumentationParameters.None> {
    private static final String ALVO = "br/com/hubweb/GeckoExterno";
    private static final Set<String> OBRIGATORIAS = Set.of("org/mozilla/gecko/mozglue/GeckoLoader", "org/mozilla/gecko/GeckoThread");

    @Override
    public boolean isInstrumentable(ClassData dados) {
        return dados.getClassName().startsWith("org.mozilla.");
    }

    @Override
    public ClassVisitor createClassVisitor(ClassContext contexto, ClassVisitor proximo) {
        return new ClassVisitor(Opcodes.ASM9, proximo) {
            private String classe;
            private int desvios;

            @Override
            public void visit(int v, int acesso, String nome, String assinatura, String pai, String[] interfaces) {
                classe = nome;
                super.visit(v, acesso, nome, assinatura, pai, interfaces);
            }

            @Override
            public MethodVisitor visitMethod(int acesso, String nome, String desc, String assinatura, String[] excecoes) {
                return new MethodVisitor(Opcodes.ASM9, super.visitMethod(acesso, nome, desc, assinatura, excecoes)) {
                    @Override
                    public void visitMethodInsn(int op, String dono, String metodo, String d, boolean itf) {
                        String novo = null;
                        if (dono.equals("java/lang/System") && metodo.equals("loadLibrary")) novo = "(Ljava/lang/String;)V";
                        else if (dono.equals("dalvik/system/BaseDexClassLoader") && metodo.equals("findLibrary"))
                            novo = "(Ldalvik/system/BaseDexClassLoader;Ljava/lang/String;)Ljava/lang/String;";
                        else if (dono.equals("android/content/Context") && metodo.equals("getPackageResourcePath"))
                            novo = "(Landroid/content/Context;)Ljava/lang/String;";
                        if (novo == null) { super.visitMethodInsn(op, dono, metodo, d, itf); return; }
                        desvios++;
                        super.visitMethodInsn(Opcodes.INVOKESTATIC, ALVO, metodo, novo, false);
                    }
                };
            }

            @Override
            public void visitEnd() {
                if (desvios == 0 && OBRIGATORIAS.contains(classe))
                    throw new IllegalStateException(classe + " mudou nesta versão do GeckoView: reveja o DesvioGecko");
                super.visitEnd();
            }
        };
    }
}
