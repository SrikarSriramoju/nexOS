package worker

import (
 "bytes"
 "encoding/json"
 "io"
 "log"
 "net"
 "time"
)

const workerIOTimeout=20*time.Second

func handleConnection(conn net.Conn, allowedUser string){
 defer conn.Close(); _=conn.SetDeadline(time.Now().Add(workerIOTimeout))
 uConn,ok:=conn.(*net.UnixConn);if !ok{sendError(conn,"req-unknown",ErrInternalError);return}
 if ec:=AuthenticatePeer(uConn,allowedUser);ec!=nil{sendError(conn,"req-unknown",ec.Code);return}
 data,err:=io.ReadAll(io.LimitReader(conn,4097));if err!=nil||len(data)==0||len(data)>4096{sendError(conn,"req-unknown",ErrInvalidRequest);return}
 var envelope map[string]json.RawMessage; dec:=json.NewDecoder(bytesReader(data))
 if err:=dec.Decode(&envelope);err!=nil||envelope==nil{sendError(conn,"req-unknown",ErrInvalidRequest);return}
 var action string;if raw,ok:=envelope["action"];!ok||json.Unmarshal(raw,&action)!=nil{sendError(conn,"req-unknown",ErrInvalidRequest);return}
 var extra any;if err:=dec.Decode(&extra);err!=io.EOF{sendError(conn,"req-unknown",ErrInvalidRequest);return}
 switch action{
 case ActionMount:
  var req MountRequest;if err:=json.Unmarshal(data,&req);err!=nil{sendError(conn,"req-unknown",ErrInvalidRequest);return}
  if ec:=ValidateRequest(&req);ec!=nil{sendError(conn,req.RequestID,ec.Code);return}
  result,ec:=PerformMount(req);if ec!=nil{sendError(conn,req.RequestID,ec.Code);return}
  writeMountResponse(conn,req,result)
 case ActionUnmount:
  var req UnmountRequest;if err:=json.Unmarshal(data,&req);err!=nil{sendError(conn,"req-unknown",ErrInvalidRequest);return}
  if ec:=ValidateUnmountRequest(&req);ec!=nil{sendError(conn,req.RequestID,ec.Code);return}
  result,ec:=PerformUnmount(req);if ec!=nil{sendError(conn,req.RequestID,ec.Code);return}
  writeUnmountResponse(conn,req,result)
 default: sendError(conn,"req-unknown",ErrInvalidRequest)
 }
}
func bytesReader(data []byte)*bytes.Reader{return bytes.NewReader(data)}
func writeMountResponse(conn net.Conn,req MountRequest,result *MountResult){
 resp:=MountResponse{Version:ProtocolVersion,RequestID:req.RequestID,Status:StatusSuccess,Data:&MountData{Device:result.Device,ResolvedDevice:result.ResolvedDevice,FileSystem:result.Filesystem,MountPoint:result.MountPoint,Mounted:result.Mounted,ReadOnly:result.ReadOnly}}
 if err:=json.NewEncoder(conn).Encode(resp);err!=nil{log.Printf("worker response write error request=%s: %v",req.RequestID,err)}
}
func writeUnmountResponse(conn net.Conn,req UnmountRequest,result *UnmountResult){
 resp:=UnmountResponse{Version:ProtocolVersion,RequestID:req.RequestID,Status:StatusSuccess,Data:&UnmountData{Device:result.Device,ResolvedDevice:result.ResolvedDevice,FileSystem:result.Filesystem,MountPoint:result.MountPoint,Mounted:result.Mounted}}
 if err:=json.NewEncoder(conn).Encode(resp);err!=nil{log.Printf("worker response write error request=%s: %v",req.RequestID,err)}
}
func sendError(conn net.Conn,reqID,code string){resp:=MountResponse{Version:ProtocolVersion,RequestID:reqID,Status:StatusFailure,Error:&code};_ = json.NewEncoder(conn).Encode(resp)}
func Serve(l net.Listener,allowedUser string)error{for{conn,err:=l.Accept();if err!=nil{return err};handleConnection(conn,allowedUser)}}
