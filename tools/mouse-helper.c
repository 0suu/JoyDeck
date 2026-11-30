/* Loopback input helper launched through the authorized Android shell. */
#include <arpa/inet.h>
#include <errno.h>
#include <fcntl.h>
#include <linux/uhid.h>
#include <poll.h>
#include <signal.h>
#include <spawn.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/time.h>
#include <sys/wait.h>
#include <time.h>
#include <unistd.h>

static const uint8_t descriptor[]={
 0x05,0x01,0x09,0x02,0xa1,0x01,0x09,0x01,0xa1,0x00,
 0x05,0x09,0x19,0x01,0x29,0x02,0x15,0x00,0x25,0x01,
 0x75,0x01,0x95,0x02,0x81,0x02,0x75,0x06,0x95,0x01,0x81,0x03,
 0x05,0x01,0x09,0x30,0x09,0x31,0x16,0x00,0x80,0x26,0xff,0x7f,
 0x75,0x10,0x95,0x02,0x81,0x06,
 0x09,0x38,0x15,0x81,0x25,0x7f,0x75,0x08,0x95,0x01,0x81,0x06,0xc0,0xc0
};
static int receive(int fd,void *dst,size_t n){
 uint8_t *p=dst;
 while(n){ssize_t m=recv(fd,p,n,0); if(m<=0)return -1; p+=m;n-=(size_t)m;}
 return 0;
}
static int report(int fd, unsigned b, int16_t x, int16_t y, int8_t wheel){
 struct uhid_event ev={.type=UHID_INPUT2};ev.u.input2.size=6;
 ev.u.input2.data[0]=(uint8_t)b;
 ev.u.input2.data[1]=(uint8_t)x;ev.u.input2.data[2]=(uint8_t)((uint16_t)x>>8);
 ev.u.input2.data[3]=(uint8_t)y;ev.u.input2.data[4]=(uint8_t)((uint16_t)y>>8);ev.u.input2.data[5]=(uint8_t)wheel;
 return write(fd,&ev,sizeof ev)==sizeof ev?0:-1;
}
static int create_device(int fd,const char *name,const uint8_t *desc,size_t size){
 struct uhid_event ev={.type=UHID_CREATE2};
 snprintf((char*)ev.u.create2.name,sizeof ev.u.create2.name,"%s",name);
 ev.u.create2.bus=0x0003; // BUS_USB, standard HID descriptor semantics
 ev.u.create2.vendor=0;ev.u.create2.product=0;
 ev.u.create2.rd_size=(uint16_t)size;memcpy(ev.u.create2.rd_data,desc,size);
 return write(fd,&ev,sizeof ev)==sizeof ev?0:-1;
}
static int token_valid(const char *s){
 if(strlen(s)!=32)return 0;
 for(int i=0;i<32;i++)if(!strchr("0123456789abcdefABCDEF",s[i]))return 0;
 return 1;
}
/* Wire key IDs 2 through 5 map to four consumer-control bits in order. */
static const uint8_t keys_descriptor[]={
 0x05,0x0c,0x09,0x01,0xa1,0x01,
 0x15,0x00,0x25,0x01,
 0x0a,0x24,0x02,0x09,0xe9,0x09,0xea,0x09,0xe2,
 0x75,0x01,0x95,0x04,0x81,0x02,0x75,0x04,0x95,0x01,0x81,0x03,0xc0
};
static int key_report(int fd,uint8_t b){
 struct uhid_event ev={.type=UHID_INPUT2};
 ev.u.input2.size=1;ev.u.input2.data[0]=b;
 return write(fd,&ev,sizeof ev)==sizeof ev?0:-1;
}
static int wait_for_device(int fd){
 for(int i=0;i<12;i++){
   struct pollfd ready={.fd=fd,.events=POLLIN};
   if(poll(&ready,1,100)<=0)continue;
   struct uhid_event ev={0};
   if(read(fd,&ev,sizeof ev)>0 && ev.type==UHID_START)return 1;
 }
 return 0;
}
static void destroy_device(int fd){
 struct uhid_event ev={.type=UHID_DESTROY};(void)write(fd,&ev,sizeof ev);close(fd);
}
extern char **environ;
enum {OPEN_LAUNCHER=4, RECENTER_VIEW=5, OPEN_RECENTS=6, OPEN_QUICK_SETTINGS=7};
/* AURA's Quick Settings shortcut is Meta+Shift+Esc. */
static void system_shortcut(pid_t *child,uint8_t shortcut){
 if(*child>0){
   int status;
   if(waitpid(*child,&status,WNOHANG)==0)return;
   *child=0;
 }
 char *const launcher[]={"/system/bin/input","keyevent","117",NULL};
 char *const center[]={"/system/bin/input","keycombination","-t","50","117","46",NULL};
 char *const recents[]={"/system/bin/input","keyevent","KEYCODE_APP_SWITCH",NULL};
 char *const quick_keys[]={"/system/bin/input","keycombination","-t","50","KEYCODE_META_LEFT","KEYCODE_SHIFT_LEFT","KEYCODE_ESCAPE",NULL};
 char *const *args;
 switch(shortcut){
  case OPEN_LAUNCHER: args=launcher;break;
  case RECENTER_VIEW: args=center;break;
  case OPEN_RECENTS: args=recents;break;
  case OPEN_QUICK_SETTINGS: args=quick_keys;break;
  default:return;
 }
 pid_t started;
 if(posix_spawn(&started,args[0],NULL,NULL,args,environ)==0)*child=started;
}
static int serve(int cl){
 int flags=O_RDWR|O_CLOEXEC|O_NONBLOCK;
 int fd=open("/dev/uhid",flags),keys=-1;
 pid_t shortcut_child=0;
 if(fd<0){perror("AURA OS /dev/uhid unavailable");return 3;}
 if(create_device(fd,"JoyDeck Relative Mouse",descriptor,sizeof descriptor)){close(fd);return 6;}
 int started=wait_for_device(fd);uint8_t in[5],hello=0x46,ack=0x41,buttons=0;
 if(started && send(cl,&hello,1,0)==1){
  for(;;){
   if(receive(cl,in,1))break;
   if(in[0]==0){if(send(cl,&ack,1,0)!=1)break;continue;}
   if(in[0]==3){
    if(receive(cl,in,1)||(in[0]!=1&&in[0]!=255))break;
    if(report(fd,buttons,0,0,in[0]==1?1:-1))break;
    continue;
   }
   if(in[0]>=OPEN_LAUNCHER&&in[0]<=OPEN_QUICK_SETTINGS){system_shortcut(&shortcut_child,in[0]);continue;}
   if(in[0]==2){
    if(receive(cl,in,1)||in[0]<2||in[0]>5)break;
    if(keys<0){
      keys=open("/dev/uhid",flags);
      if(keys<0)continue;
      if(create_device(keys,"JoyDeck System Keys",keys_descriptor,sizeof keys_descriptor)||!wait_for_device(keys)){
        close(keys);keys=-1;continue;
      }
    }
    if(key_report(keys,(uint8_t)(1u<<(in[0]-2)))||key_report(keys,0))break;
    continue;
   }
   if(in[0]!=1 || receive(cl,in,5))break;
   int16_t x=(int16_t)((in[0]<<8)|in[1]), y=(int16_t)((in[2]<<8)|in[3]);
   if(in[4]>3 || x>8192 || x < -8192 || y>8192 || y < -8192)break;
   buttons=in[4];
   if(report(fd,buttons,x,y,0))break;
  }
 }
 report(fd,0,0,0,0);destroy_device(fd);
 if(keys>=0){key_report(keys,0);destroy_device(keys);}
 if(shortcut_child>0&&waitpid(shortcut_child,NULL,WNOHANG)==0){
   // The child issues only a single bounded key gesture; do not keep it tied
   // to a mouse socket that may close while SystemUI takes focus.
   (void)waitpid(shortcut_child,NULL,0);
 }
 return started?0:6;
}
static int64_t millis(void){
 struct timespec now={0};
 if(clock_gettime(CLOCK_BOOTTIME,&now)<0)return -1;
 return now.tv_sec*1000LL+now.tv_nsec/1000000LL;
}
int main(int argc,char **argv) {
 if(argc!=2||!token_valid(argv[1])){fprintf(stderr,"Expected 32 hexadecimal characters.\n");return 2;}
 signal(SIGPIPE,SIG_IGN);
 int probe=open("/dev/uhid",O_RDWR|O_CLOEXEC|O_NONBLOCK);
 if(probe<0){perror("AURA OS /dev/uhid unavailable to this authorized shell");return 3;}close(probe);
 int srv=socket(AF_INET,SOCK_STREAM|SOCK_CLOEXEC,0),reuse=1;
 struct sockaddr_in address={.sin_family=AF_INET,.sin_port=htons(37630),.sin_addr.s_addr=htonl(INADDR_LOOPBACK)};
 if(srv<0||setsockopt(srv,SOL_SOCKET,SO_REUSEADDR,&reuse,sizeof reuse)<0||
    bind(srv,(struct sockaddr*)&address,sizeof address)<0||listen(srv,2)<0){
   perror("Local mouse listener");if(srv>=0)close(srv);return 4;
 }
 puts("JoyDeck: waiting for reusable app sessions on device loopback.");fflush(stdout);
 /* The acceptance deadline is checked between sessions. Active sessions can finish normally. */
 int64_t start=millis(), limit=86400000LL;
 int result=0;
 for(;;){
   int64_t now=millis();
   if(now<0||start<0||now-start>=limit)break;
   struct pollfd waiting={.fd=srv,.events=POLLIN};
   if(poll(&waiting,1,(int)(limit-(now-start)))<=0)break;
   int cl=accept4(srv,NULL,NULL,SOCK_CLOEXEC);if(cl<0)break;
   struct timeval timeout={.tv_sec=2};uint8_t in[32];unsigned diff=1;
   if(!setsockopt(cl,SOL_SOCKET,SO_RCVTIMEO,&timeout,sizeof timeout)&&
      !setsockopt(cl,SOL_SOCKET,SO_SNDTIMEO,&timeout,sizeof timeout)&&!receive(cl,in,32)){
     diff=0;for(int i=0;i<32;i++)diff|=(unsigned)(in[i]^(uint8_t)argv[1][i]);
   }
   if(!diff)result=serve(cl);
   close(cl);
 }
 close(srv);return result;
}
