package Playground;
import java.io.*;
import java.math.*;
import java.security.*;
import java.text.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import java.util.regex.*;
import java.util.stream.*;
import static java.util.stream.Collectors.joining;
import static java.util.stream.Collectors.toList;

public class Test {
    public static void main(String[] args){
        List<Integer> responseTimes = new ArrayList<>(List.of(5,4,3,7,6,3,-1,2));
        int result=findSmallestMissingPositive(responseTimes);
        System.out.println(result);
        //[100, 200, 150,300]
        //[5, 4, 3, 7, 6, 3, -1, 2]
        //orderNumbers = [3, 4, -1, 1]
    }

    public static int findSmallestMissingPositive(List<Integer> orderNumbers) {
        int smallestNumber=0;
        for(int currentNumber : orderNumbers){
            if(smallestNumber > currentNumber || smallestNumber<=0)
            {
                smallestNumber=currentNumber;
            }
        }
        return smallestNumber;
    }

}
