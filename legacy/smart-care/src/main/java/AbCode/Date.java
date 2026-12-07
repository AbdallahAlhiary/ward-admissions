package AbCode;

public class Date {
	private int day;
	private int month;
	private int year;
	
	public Date(int day, int month, int year) {
		Set_Date(day, month, year);
	}
	
	public void Set_Date(int day, int month, int year) {
		this.day = day;
		this.month = month;
		this.year = year;
	}
	
	public String Get_Date() {
		return day + "/" + month + "/" + year;
	}
}