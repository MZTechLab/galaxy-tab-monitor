#include <linux/fb.h>
#include <sys/ioctl.h>
#include <sys/mman.h>
#include <fcntl.h>
#include <unistd.h>
#include <stdio.h>
#include <stdint.h>
#include <string.h>
#include <signal.h>
static uint32_t saved[960*96];
int main(int argc,char **argv){
 int fd=open("/dev/graphics/fb0",O_RDWR);
 struct fb_var_screeninfo v;
 struct fb_fix_screeninfo f;
 if(fd<0 || ioctl(fd,FBIOGET_VSCREENINFO,&v)<0 || ioctl(fd,FBIOGET_FSCREENINFO,&f)<0){
 perror("fb0");return 1;}
 printf("%ux%u virtual=%ux%u offset=%u,%u bpp=%u stride=%u bytes=%u RGB=%u,%u,%u\n",v.xres,v.yres,v.xres_virtual,v.yres_virtual,v.xoffset,v.yoffset,v.bits_per_pixel,f.line_length,f.smem_len,v.red.offset,v.green.offset,v.blue.offset);
 if(argc!=2 || strcmp(argv[1],"test")) return 0;
 if(v.xres!=1280||v.yres!=800||v.xres_virtual!=1280||v.yres_virtual!=1600||
 v.xoffset||v.yoffset>800||v.bits_per_pixel!=32||f.line_length!=5120||
 f.smem_len<8192000||v.red.length!=8||v.green.length!=8||v.blue.length!=8||
 v.red.offset>24||v.green.offset>24||v.blue.offset>24){
 puts("STOP: inny format ekranu");return 2;}
 volatile uint32_t *p=mmap(NULL,8192000,PROT_READ|PROT_WRITE,MAP_SHARED,fd,0);
 if(p==MAP_FAILED){perror("mmap");return 3;}
 uint32_t r=255u<<v.red.offset,g=255u<<v.green.offset,b=255u<<v.blue.offset;
 uint32_t colors[]={r,g,b,r|g|b};
 for(int i=0;i<4;i++) colors[i]|=~(r|g|b);
 p+=(v.yoffset+352)*1280+160;
 signal(SIGHUP,SIG_IGN);signal(SIGINT,SIG_IGN);signal(SIGTERM,SIG_IGN);
 for(int pass=0;pass<2;pass++){
 for(unsigned i=0;i<960*96;i++){
 unsigned j=i/960*1280+i%960;
 uint32_t c=colors[i%960/240];
 if(!pass){saved[i]=p[j];p[j]=c;}
 else if(p[j]==c)p[j]=saved[i];
 }
 if(!pass)sleep(3);
 }
 puts("Test zakonczony");return 0;
}
