package worker
import("regexp";"strings")
var mountNameRegex=regexp.MustCompile("^[a-zA-Z0-9._-]{1,64}$")
func ValidateRequest(req *MountRequest)*ErrorCode{
 if req.Version==""||len(req.Version)>16||req.Version!=ProtocolVersion{return NewErrorCode(ErrInvalidRequest,"invalid or unsupported version")}
 if req.RequestID==""||len(req.RequestID)>128{return NewErrorCode(ErrInvalidRequest,"invalid requestId length")}
 if req.Action!=ActionMount{return NewErrorCode(ErrInvalidRequest,"unsupported action")}
 if req.Device==""||len(req.Device)>256||!strings.HasPrefix(req.Device,"/dev/disk/by-id/usb-"){return NewErrorCode(ErrForbidden,"invalid device path")}
 if req.MountName==""||len(req.MountName)>64||req.MountName=="."||req.MountName==".."||!mountNameRegex.MatchString(req.MountName){return NewErrorCode(ErrForbidden,"invalid mountName")}
 if !allowedFilesystem(req.FileSystem){return NewErrorCode(ErrForbidden,"unsupported filesystem")};return nil
}
func ValidateUnmountRequest(req *UnmountRequest)*ErrorCode{
 if req.Version==""||len(req.Version)>16||req.Version!=ProtocolVersion{return NewErrorCode(ErrInvalidRequest,"invalid or unsupported version")}
 if req.RequestID==""||len(req.RequestID)>128{return NewErrorCode(ErrInvalidRequest,"invalid requestId length")}
 if req.Action!=ActionUnmount{return NewErrorCode(ErrInvalidRequest,"unsupported action")}
 if req.Device==""||len(req.Device)>256||!strings.HasPrefix(req.Device,"/dev/disk/by-id/usb-"){return NewErrorCode(ErrForbidden,"invalid device path")}
 if req.MountName==""||len(req.MountName)>64||req.MountName=="."||req.MountName==".."||!mountNameRegex.MatchString(req.MountName){return NewErrorCode(ErrForbidden,"invalid mountName")}
 if !allowedFilesystem(req.FileSystem){return NewErrorCode(ErrForbidden,"unsupported filesystem")};return nil
}
func allowedFilesystem(fs string)bool{switch fs{case"ext4","vfat","exfat","ntfs3":return true;default:return false}}
