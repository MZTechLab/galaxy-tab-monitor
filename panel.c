#include <linux/fb.h>
#include <sys/ioctl.h>
#include <sys/mman.h>
#include <fcntl.h>
#include <unistd.h>
#include <stdio.h>
#include <stdint.h>
#include <string.h>
#include <signal.h>
#include "art.h"
#define N (1280*800)
static unsigned old[N],frame[N];
static volatile sig_atomic_t done;
static void stop(int s){done=1;}
static void draw(int n,int width,int h,int pos){
 const unsigned *a=art[n];
 int k=0;
 while(k<width*h){
  unsigned count=*a++,color=*a++;
  while(count--){frame[pos+k/width*1280+k%width]=color;k++;}
 }
}
static int valid(int fd){
 struct fb_var_screeninfo v;
 return !ioctl(fd,FBIOGET_VSCREENINFO,&v)&&v.xres==1280&&v.yres==800&&
 v.xres_virtual==1280&&v.yres_virtual==1600&&!v.xoffset&&!v.yoffset&&
 v.bits_per_pixel==32&&v.red.offset==0&&v.green.offset==8&&v.blue.offset==16;
}
int main(void){
 int fd=open("/dev/graphics/fb0",O_RDWR);
 struct fb_fix_screeninfo f;
 if(fd<0||!valid(fd)||ioctl(fd,FBIOGET_FSCREENINFO,&f)||f.line_length!=5120||f.smem_len<sizeof old){
 puts("STOP: fb0 poza oczekiwanym trybem");return 1;}
 unsigned *p=mmap(NULL,sizeof old,3,MAP_SHARED,fd,0);
 if(p==MAP_FAILED){perror("mmap");return 2;}
 signal(SIGINT,stop);signal(SIGHUP,stop);signal(SIGTERM,stop);
 memcpy(old,p,sizeof old);
 draw(0,1280,800,0);
 int written=0;
 for(int n=15;n&&!done;n--){
 if(!valid(fd)){puts("Zmiana trybu");break;}
 if(written&&memcmp(p,frame,sizeof frame)){puts("Inny proces zmienil bufor");break;}
 draw(n,200,84,66*1280+1020);
 for(int y=728;y<744;y++)for(int x=70;x<1210;x++)frame[y*1280+x]=x<70+n*76?0xffbde653:0xff3b2718;
 memcpy(p,frame,sizeof frame);written=1;
 if(n==15){
 int pan=open("/sys/class/graphics/fb0/pan",O_WRONLY);
 if(pan<0||write(pan,"0,0\n",4)!=4){perror("pan");break;}
 close(pan);}
 printf("%d s\n",n);fflush(stdout);sleep(1);
 }
 if(written){
 volatile unsigned *q=p;
 for(int i=0;i<N;i++)if(q[i]==frame[i])q[i]=old[i];
 }
 puts("Koniec");
}
