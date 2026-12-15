package io.linguaspace.translation;
import io.linguaspace.translation.IChanges;
interface ITranslations {
    int connect(String app, IChanges client);
    void disconnect(IChanges client);
    void unityReport(String app, int status, int writes, int restores, in String[] missing);
    String[] lookup(String app, in String[] originals, boolean useNetwork);
}
