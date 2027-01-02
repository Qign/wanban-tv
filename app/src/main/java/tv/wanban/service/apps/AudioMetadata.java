package tv.wanban.service.apps;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
/** Exact WAV frame accounting, independent of compressed file size or duration rounding. */
final class AudioMetadata {
    private static long uint(RandomAccessFile f)throws IOException{return Integer.toUnsignedLong(Integer.reverseBytes(f.readInt()));}
    private static int ushort(RandomAccessFile f)throws IOException{return Short.toUnsignedInt(Short.reverseBytes(f.readShort()));}
    static AppAudio.Info wav(File file)throws IOException{
        try(RandomAccessFile f=new RandomAccessFile(file,"r")){
            if(f.length()<12||f.readInt()!=0x52494646)return null;
            long end=uint(f)+8;
            if(end>f.length()||f.readInt()!=0x57415645)return null;
            int channels=0,rate=0,align=0,format=0,bits=0;long data=0;
            while(f.getFilePointer()+8<=end){
                int id=f.readInt();long size=uint(f),pos=f.getFilePointer();
                if(size>end-pos)return null;
                if(id==0x666d7420){
                    if(size<16)return null;
                    format=ushort(f);channels=ushort(f);long hz=uint(f);uint(f);align=ushort(f);bits=ushort(f);
                    if(hz>192000)return null;rate=(int)hz;
                }else if(id==0x64617461)data+=size;
                f.seek(pos+size+(size&1));
            }
            if((format!=1&&format!=3)||channels<1||channels>2||rate<8000||align<=0||bits<8||bits>32||align!=channels*((bits+7)/8)||data==0||data%align!=0)return null;
            long frames=data/align;
            return new AppAudio.Info(frames*channels*2,(frames*1000+rate-1)/rate);
        }
    }
}
